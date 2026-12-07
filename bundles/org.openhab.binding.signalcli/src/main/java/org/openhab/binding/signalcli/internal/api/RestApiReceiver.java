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

import static org.openhab.binding.signalcli.internal.SignalCliBindingConstants.*;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.websocket.client.WebSocketClient;
import org.openhab.binding.signalcli.internal.api.dto.RestApiDto.About;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/**
 * Receives messages from signal-cli-rest-api.
 * <p>
 * How messages are received depends on the mode of the container, which is queried on every (re)connect: in
 * {@code json-rpc} mode they are pushed via a WebSocket, in the other modes they have to be fetched periodically,
 * which starts signal-cli for every request.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class RestApiReceiver implements MessageReceiver {

    static final String MODE_JSON_RPC = "json-rpc";
    static final long INITIAL_RECONNECT_DELAY_SECONDS = 5;
    static final long MAX_RECONNECT_DELAY_SECONDS = 300;
    private static final String EVENT_TYPE_RECEIVE = "receive";

    private final Logger logger = LoggerFactory.getLogger(RestApiReceiver.class);

    private final RestApiClient client;
    private final WebSocketClient webSocketClient;
    private final ScheduledExecutorService scheduler;
    private final Duration pollingInterval;
    private final ReceiveListener listener;

    private final Object lock = new Object();
    private boolean running;
    /** Incremented on every (re)connect and stop, so callbacks of an old connection are ignored. */
    private int connection;
    private boolean connected;
    private long reconnectDelaySeconds = INITIAL_RECONNECT_DELAY_SECONDS;
    private @Nullable ScheduledFuture<?> job;
    private @Nullable Request request;
    private @Nullable RestApiWebSocket webSocket;

    /**
     * @param pollingInterval interval for fetching messages if the container does not run in {@code json-rpc} mode
     */
    public RestApiReceiver(RestApiClient client, WebSocketClient webSocketClient, ScheduledExecutorService scheduler,
            Duration pollingInterval, ReceiveListener listener) {
        this.client = client;
        this.webSocketClient = webSocketClient;
        this.scheduler = scheduler;
        this.pollingInterval = pollingInterval;
        this.listener = listener;
    }

    @Override
    public void start() {
        synchronized (lock) {
            if (running) {
                return;
            }
            running = true;
            reconnectDelaySeconds = INITIAL_RECONNECT_DELAY_SECONDS;
        }
        connect();
    }

    @Override
    public void stop() {
        Connection closed;
        synchronized (lock) {
            running = false;
            connection++;
            closed = detachConnection();
        }
        closed.close();
    }

    /**
     * Resources of a connection, closed outside of {@link #lock} as closing may invoke callbacks.
     */
    private record Connection(@Nullable ScheduledFuture<?> job, @Nullable Request request,
            @Nullable RestApiWebSocket webSocket) {

        void close() {
            ScheduledFuture<?> localJob = job;
            if (localJob != null) {
                localJob.cancel(false);
            }
            Request localRequest = request;
            if (localRequest != null) {
                localRequest.abort(new CancellationException("Receiver stopped"));
            }
            RestApiWebSocket localWebSocket = webSocket;
            if (localWebSocket != null) {
                localWebSocket.close();
            }
        }
    }

    /** Must be called with {@link #lock} held. */
    private Connection detachConnection() {
        Connection detached = new Connection(job, request, webSocket);
        connected = false;
        job = null;
        request = null;
        webSocket = null;
        return detached;
    }

    private void connect() {
        int current;
        synchronized (lock) {
            if (!running) {
                return;
            }
            current = ++connection;
            job = null;
        }
        logger.debug("Querying the mode of signal-cli-rest-api");
        client.about(about -> onAbout(current, about), (reason, configurationProblem) -> {
            if (isCurrent(current)) {
                disconnected(current, reason, configurationProblem);
            }
        });
    }

    private boolean isCurrent(int current) {
        synchronized (lock) {
            return running && connection == current;
        }
    }

    private void onAbout(int current, About about) {
        boolean webSocketMode = MODE_JSON_RPC.equals(about.mode());
        Map<String, String> properties = connectionProperties(about, webSocketMode);
        if (webSocketMode) {
            RestApiWebSocket socket = new RestApiWebSocket(webSocketClient, client.receiveWebSocketUri(),
                    client.getAuthorization(), new WebSocketListener(current, properties));
            synchronized (lock) {
                if (!running || connection != current) {
                    return;
                }
                webSocket = socket;
            }
            logger.debug("Connecting to the receive WebSocket of signal-cli-rest-api");
            socket.connect();
        } else {
            logger.debug("signal-cli-rest-api runs in {} mode; fetching messages every {} s", about.mode(),
                    pollingInterval.toSeconds());
            poll(current, properties);
        }
    }

    private Map<String, String> connectionProperties(About about, boolean webSocketMode) {
        Map<String, String> properties = new HashMap<>();
        properties.put(PROPERTY_SERVER, "signal-cli-rest-api");
        // the fields are missing if the server is not signal-cli-rest-api or a very old version of it
        @Nullable
        String mode = about.mode();
        if (mode != null) {
            properties.put(PROPERTY_SERVER_MODE, mode);
        }
        @Nullable
        String version = about.version();
        if (version != null) {
            properties.put(PROPERTY_SERVER_VERSION, version);
        }
        properties.put(PROPERTY_RECEIVE_METHOD,
                webSocketMode ? "WebSocket" : "Polling every " + pollingInterval.toSeconds() + " s");
        return properties;
    }

    private void poll(int current, Map<String, String> properties) {
        synchronized (lock) {
            if (!running || connection != current) {
                return;
            }
            job = null;
        }
        Request pollRequest = client.receive(events -> {
            if (!isCurrent(current)) {
                return;
            }
            onConnected(current, properties);
            events.forEach(this::notifyReceived);
            synchronized (lock) {
                if (running && connection == current) {
                    request = null;
                    job = scheduler.schedule(() -> poll(current, properties), pollingInterval.toMillis(),
                            TimeUnit.MILLISECONDS);
                }
            }
        }, (reason, configurationProblem) -> {
            if (isCurrent(current)) {
                disconnected(current, reason, configurationProblem);
            }
        });
        synchronized (lock) {
            if (running && connection == current && job == null) {
                request = pollRequest;
            }
        }
    }

    private void onConnected(int current, Map<String, String> properties) {
        synchronized (lock) {
            if (!running || connection != current || connected) {
                return;
            }
            connected = true;
            reconnectDelaySeconds = INITIAL_RECONNECT_DELAY_SECONDS;
        }
        logger.debug("Connected to signal-cli-rest-api");
        listener.onConnected(properties);
    }

    private void notifyReceived(String event) {
        try {
            JsonElement element = JsonParser.parseString(event);
            if (element instanceof JsonObject object && object.has("error") && !object.has("envelope")) {
                // e.g. a message that could not be decrypted
                logger.debug("signal-cli-rest-api reported an error: {}", object.get("error"));
                return;
            }
        } catch (JsonParseException e) {
            logger.debug("Ignoring invalid message from signal-cli-rest-api: {}", e.getMessage());
            return;
        }
        try {
            listener.onEvent(EVENT_TYPE_RECEIVE, event);
        } catch (RuntimeException e) {
            logger.warn("Failed to process message from signal-cli-rest-api: {}", e.getMessage(), e);
        }
    }

    private void disconnected(int current, String reason, boolean configurationProblem) {
        long delay;
        Connection closed;
        synchronized (lock) {
            if (!running || connection != current) {
                return;
            }
            connection++;
            closed = detachConnection();
            delay = reconnectDelaySeconds;
            reconnectDelaySeconds = Math.min(delay * 2, MAX_RECONNECT_DELAY_SECONDS);
            job = scheduler.schedule(this::connect, delay, TimeUnit.SECONDS);
        }
        closed.close();
        logger.debug("{}; reconnecting in {} s", reason, delay);
        listener.onDisconnected(reason, configurationProblem);
    }

    private class WebSocketListener implements RestApiWebSocket.Listener {

        private final int current;
        private final Map<String, String> properties;

        WebSocketListener(int current, Map<String, String> properties) {
            this.current = current;
            this.properties = properties;
        }

        @Override
        public void onOpen() {
            onConnected(current, properties);
        }

        @Override
        public void onText(String text) {
            if (isCurrent(current)) {
                notifyReceived(text);
            }
        }

        @Override
        public void onClosed(String reason) {
            disconnected(current, reason, false);
        }
    }
}
