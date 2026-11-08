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

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.openhab.binding.signalcli.internal.api.ServerSentEventParser.ServerSentEvent;

/**
 * Tests for {@link ServerSentEventParser}.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
class ServerSentEventParserTest {

    private final List<ServerSentEvent> events = new ArrayList<>();
    private final ServerSentEventParser parser = new ServerSentEventParser(events::add);

    private void feed(String text) {
        parser.feed(ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void parsesSignalCliEvent() {
        feed("id:1700000000000-1\nevent:receive\ndata:{\"account\":\"+49123\"}\n\n");

        assertEquals(List.of(new ServerSentEvent("1700000000000-1", "receive", "{\"account\":\"+49123\"}")), events);
        assertEquals("1700000000000-1", parser.getLastEventId());
    }

    @Test
    void ignoresKeepAliveComments() {
        feed(":\n:\n");

        assertTrue(events.isEmpty());
    }

    @Test
    void joinsMultipleDataLinesAndStripsOneLeadingSpace() {
        feed("data: first\ndata:  second\n\n");

        assertEquals(List.of(new ServerSentEvent(null, "message", "first\n second")), events);
    }

    @Test
    void supportsCrLfAndCrLineEndings() {
        feed("event:a\r\ndata:1\r\n\r\nevent:b\rdata:2\r\r");

        assertEquals(List.of(new ServerSentEvent(null, "a", "1"), new ServerSentEvent(null, "b", "2")), events);
    }

    @Test
    void handlesCrLfSplitAcrossChunks() {
        feed("data:1\r");
        feed("\n\r");
        feed("\n");

        assertEquals(List.of(new ServerSentEvent(null, "message", "1")), events);
    }

    @Test
    void handlesMultiByteCharacterSplitAcrossChunks() {
        byte[] bytes = "data:Grüße 👋\n\n".getBytes(StandardCharsets.UTF_8);
        // split inside the UTF-8 sequence of "ü"
        int split = "data:Gr".getBytes(StandardCharsets.UTF_8).length + 1;
        parser.feed(ByteBuffer.wrap(Arrays.copyOfRange(bytes, 0, split)));
        parser.feed(ByteBuffer.wrap(Arrays.copyOfRange(bytes, split, bytes.length)));

        assertEquals(List.of(new ServerSentEvent(null, "message", "Grüße 👋")), events);
    }

    @Test
    void keepsLastEventIdForFollowingEvents() {
        feed("id:7\ndata:a\n\ndata:b\n\n");

        assertEquals("7", events.get(1).id());
    }

    @Test
    void doesNotDispatchEventWithoutData() {
        feed("id:8\nevent:receive\n\ndata:x\n\n");

        assertEquals(List.of(new ServerSentEvent("8", "message", "x")), events);
    }

    @Test
    void dropsOverlongLineAndContinues() {
        String longLine = "data:" + "x".repeat(ServerSentEventParser.MAX_LINE_LENGTH + 10);
        feed(longLine + "\n\ndata:ok\n\n");

        assertEquals(List.of(new ServerSentEvent(null, "message", "ok")), events);
    }
}
