/*
 * Copyright (c) 2010-2026 Contributors to the openHAB project
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.signalcli.internal.api;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * Incremental parser for a {@code text/event-stream} as specified in
 * <a href="https://html.spec.whatwg.org/multipage/server-sent-events.html">HTML Living Standard</a>.
 * <p>
 * Content can be fed in arbitrary chunks; lines are only decoded once complete, so multi-byte UTF-8 characters
 * split across chunks are handled correctly. Not thread-safe; chunks must be fed sequentially.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class ServerSentEventParser {

    /**
     * @param id the last event id seen on the stream, or {@code null} if none was sent yet
     * @param type the event type, {@code message} if the event did not specify one
     */
    public record ServerSentEvent(@Nullable String id, String type, String data) {
    }

    /** Lines longer than this are dropped to keep memory bounded on a misbehaving stream. */
    static final int MAX_LINE_LENGTH = 4 * 1024 * 1024;

    private static final String DEFAULT_EVENT_TYPE = "message";

    private final Consumer<ServerSentEvent> consumer;
    private final ByteArrayOutputStream line = new ByteArrayOutputStream();
    private boolean lineTooLong;
    private boolean lastWasCarriageReturn;

    private @Nullable String lastEventId;
    private @Nullable String eventType;
    private @Nullable StringBuilder data;

    public ServerSentEventParser(Consumer<ServerSentEvent> consumer) {
        this.consumer = consumer;
    }

    public void feed(ByteBuffer content) {
        while (content.hasRemaining()) {
            byte b = content.get();
            if (b == '\n' && lastWasCarriageReturn) {
                // second half of a CRLF line ending
                lastWasCarriageReturn = false;
                continue;
            }
            lastWasCarriageReturn = b == '\r';
            if (b == '\n' || b == '\r') {
                completeLine();
            } else if (!lineTooLong) {
                if (line.size() >= MAX_LINE_LENGTH) {
                    lineTooLong = true;
                    line.reset();
                } else {
                    line.write(b);
                }
            }
        }
    }

    private void completeLine() {
        if (lineTooLong) {
            lineTooLong = false;
            return;
        }
        String text = line.toString(StandardCharsets.UTF_8);
        line.reset();
        processLine(text);
    }

    private void processLine(String text) {
        if (text.isEmpty()) {
            dispatch();
            return;
        }
        if (text.startsWith(":")) {
            // comment, used by signal-cli as keep-alive
            return;
        }
        int colon = text.indexOf(':');
        String field = colon < 0 ? text : text.substring(0, colon);
        String value = colon < 0 ? "" : text.substring(colon + 1);
        if (value.startsWith(" ")) {
            value = value.substring(1);
        }
        switch (field) {
            case "event" -> eventType = value;
            case "data" -> {
                StringBuilder localData = data;
                if (localData == null) {
                    data = new StringBuilder(value);
                } else {
                    localData.append('\n').append(value);
                }
            }
            case "id" -> {
                if (value.indexOf('\0') < 0) {
                    lastEventId = value;
                }
            }
            default -> {
                // "retry" and unknown fields are ignored
            }
        }
    }

    private void dispatch() {
        StringBuilder localData = data;
        String localType = eventType;
        data = null;
        eventType = null;
        if (localData != null) {
            consumer.accept(new ServerSentEvent(lastEventId,
                    localType == null || localType.isEmpty() ? DEFAULT_EVENT_TYPE : localType, localData.toString()));
        }
    }

    public @Nullable String getLastEventId() {
        return lastEventId;
    }
}
