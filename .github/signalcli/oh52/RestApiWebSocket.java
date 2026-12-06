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

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.websocket.api.Session;
import org.eclipse.jetty.websocket.api.StatusCode;
import org.eclipse.jetty.websocket.api.WebSocketListener;
import org.eclipse.jetty.websocket.client.ClientUpgradeRequest;
import org.eclipse.jetty.websocket.client.WebSocketClient;

/**
 * A single WebSocket connection to {@code /v1/receive/{number}} of signal-cli-rest-api in {@code json-rpc} mode.
 * <p>
 * Variant for openHAB 5.2 (Jetty 9), used by the release workflow instead of the Jetty 12 implementation of the
 * binding.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class RestApiWebSocket implements WebSocketListener {

    /** signal-cli-rest-api sends a ping every 54 seconds, so a silent connection is considered dead after this. */
    private static final Duration IDLE_TIMEOUT = Duration.ofSeconds(120);

    /**
     * Callbacks of the connection; {@link #onClosed} is called exactly once, unless the connection is closed with
     * {@link RestApiWebSocket#close()}.
     */
    interface Listener {
        void onOpen();

        void onText(String text);

        void onClosed(String reason);
    }

    private final WebSocketClient client;
    private final URI uri;
    private final @Nullable String authorization;
    private final Listener listener;
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile @Nullable Session session;

    RestApiWebSocket(WebSocketClient client, URI uri, @Nullable String authorization, Listener listener) {
        this.client = client;
        this.uri = uri;
        this.authorization = authorization;
        this.listener = listener;
    }

    void connect() {
        ClientUpgradeRequest request = new ClientUpgradeRequest();
        String localAuthorization = authorization;
        if (localAuthorization != null) {
            request.setHeader(HttpHeader.AUTHORIZATION.asString(), localAuthorization);
        }
        try {
            Future<Session> future = client.connect(this, uri, request);
            if (future instanceof CompletableFuture<Session> completable) {
                completable.whenComplete((connectedSession, failure) -> {
                    if (failure != null) {
                        notifyClosed("Connection to signal-cli-rest-api failed: " + failure.getMessage());
                    }
                });
            }
        } catch (IOException e) {
            notifyClosed("Connection to signal-cli-rest-api failed: " + e.getMessage());
        }
    }

    /**
     * Closes the connection without notifying the listener.
     */
    void close() {
        closed.set(true);
        Session localSession = session;
        if (localSession != null) {
            localSession.close(StatusCode.NORMAL, "closed by openHAB");
        }
    }

    private void notifyClosed(String reason) {
        if (closed.compareAndSet(false, true)) {
            listener.onClosed(reason);
        }
    }

    @Override
    public void onWebSocketConnect(@Nullable Session openedSession) {
        if (openedSession == null) {
            return;
        }
        if (closed.get()) {
            openedSession.close(StatusCode.NORMAL, "closed by openHAB");
            return;
        }
        openedSession.setIdleTimeout(IDLE_TIMEOUT.toMillis());
        session = openedSession;
        listener.onOpen();
    }

    @Override
    public void onWebSocketText(@Nullable String text) {
        if (text != null && !closed.get()) {
            listener.onText(text);
        }
    }

    @Override
    public void onWebSocketClose(int statusCode, @Nullable String reason) {
        notifyClosed(
                "Connection closed by signal-cli-rest-api (" + statusCode + (reason == null ? "" : " " + reason) + ")");
    }

    @Override
    public void onWebSocketError(@Nullable Throwable cause) {
        notifyClosed("Connection to signal-cli-rest-api failed: " + (cause == null ? "" : cause.getMessage()));
    }

    @Override
    public void onWebSocketBinary(byte @Nullable [] payload, int offset, int length) {
        // signal-cli-rest-api only sends text messages
    }
}
