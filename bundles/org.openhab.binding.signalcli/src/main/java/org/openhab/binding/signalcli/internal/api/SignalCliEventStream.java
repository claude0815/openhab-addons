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

import java.net.URI;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.client.api.Request;
import org.eclipse.jetty.client.api.Response;
import org.eclipse.jetty.client.api.Result;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.http.HttpMethod;
import org.eclipse.jetty.http.HttpStatus;
import org.openhab.binding.signalcli.internal.api.ServerSentEventParser.ServerSentEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps a connection to the Server-Sent Events endpoint {@code /api/v1/events} of a signal-cli daemon open and
 * reconnects with an increasing delay when it is lost.
 * <p>
 * On reconnect the id of the last received event is sent as {@code Last-Event-ID}, so signal-cli (0.14.9 or newer)
 * replays the events missed in the meantime. The first connection is made without it, so old messages are not
 * delivered again after a restart of openHAB.
 * <p>
 * The response is processed asynchronously by Jetty; no thread is blocked while waiting for events.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class SignalCliEventStream {

    public static final String EVENTS_PATH = "api/v1/events";

    /**
     * signal-cli sends a keep-alive comment every 15 seconds by default ({@code --sse-keepalive-interval}),
     * so a silent connection is considered dead after this time.
     */
    private static final long IDLE_TIMEOUT_SECONDS = 60;
    static final long INITIAL_RECONNECT_DELAY_SECONDS = 5;
    static final long MAX_RECONNECT_DELAY_SECONDS = 300;

    /**
     * Callbacks of the event stream. They are called from Jetty or scheduler threads and must not block.
     */
    public interface Listener {
        void onConnected();

        void onEvent(String type, String data);

        /**
         * @param configurationProblem {@code true} if the daemon rejected the request in a way that most likely
         *            needs a change of the configuration
         */
        void onDisconnected(String reason, boolean configurationProblem);
    }

    private final Logger logger = LoggerFactory.getLogger(SignalCliEventStream.class);

    private final HttpClient httpClient;
    private final URI eventsUri;
    private final ScheduledExecutorService scheduler;
    private final Listener listener;

    private final Object lock = new Object();
    private boolean running;
    private @Nullable Request currentRequest;
    private @Nullable ScheduledFuture<?> reconnectJob;
    private long reconnectDelaySeconds = INITIAL_RECONNECT_DELAY_SECONDS;
    private volatile @Nullable String lastEventId;

    /**
     * @param baseUri base URI of the daemon ending with a slash, e.g. {@code http://localhost:8080/}
     * @param account account to receive messages for in multi-account mode, or {@code null} for a single-account
     *            daemon
     */
    public SignalCliEventStream(HttpClient httpClient, URI baseUri, @Nullable String account,
            ScheduledExecutorService scheduler, Listener listener) {
        this.httpClient = httpClient;
        this.eventsUri = baseUri.resolve(account == null ? EVENTS_PATH
                : EVENTS_PATH + "?account=" + URLEncoder.encode(account, StandardCharsets.UTF_8));
        this.scheduler = scheduler;
        this.listener = listener;
    }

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

    /**
     * Closes the connection and cancels pending reconnects. No callbacks are invoked for the closed connection.
     */
    public void stop() {
        Request request;
        ScheduledFuture<?> job;
        synchronized (lock) {
            running = false;
            request = currentRequest;
            currentRequest = null;
            job = reconnectJob;
            reconnectJob = null;
        }
        if (job != null) {
            job.cancel(false);
        }
        if (request != null) {
            request.abort(new CancellationException("Event stream stopped"));
        }
    }

    private void connect() {
        Request request;
        synchronized (lock) {
            reconnectJob = null;
            if (!running || currentRequest != null) {
                return;
            }
            request = httpClient.newRequest(eventsUri).method(HttpMethod.GET)
                    .header(HttpHeader.ACCEPT, "text/event-stream").idleTimeout(IDLE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            String eventId = lastEventId;
            if (eventId != null) {
                request.header("Last-Event-ID", eventId);
            }
            currentRequest = request;
        }
        logger.debug("Connecting to {}", eventsUri);
        // sent outside the lock, as Jetty may notify a failure on the calling thread
        request.send(new StreamListener(request));
    }

    private boolean isCurrent(Request request) {
        synchronized (lock) {
            return running && request.equals(currentRequest);
        }
    }

    private class StreamListener extends Response.Listener.Adapter {

        private final Request request;
        private final ServerSentEventParser parser = new ServerSentEventParser(this::onServerSentEvent);
        private boolean connected;

        StreamListener(Request request) {
            this.request = request;
        }

        @Override
        public void onHeaders(@Nullable Response response) {
            if (response == null || response.getStatus() != HttpStatus.OK_200 || !isCurrent(request)) {
                return;
            }
            connected = true;
            synchronized (lock) {
                reconnectDelaySeconds = INITIAL_RECONNECT_DELAY_SECONDS;
            }
            logger.debug("Connected to {}", eventsUri);
            listener.onConnected();
        }

        @Override
        public void onContent(@Nullable Response response, @Nullable ByteBuffer content) {
            if (connected && content != null && isCurrent(request)) {
                parser.feed(content);
            }
        }

        private void onServerSentEvent(ServerSentEvent event) {
            String eventId = event.id();
            if (eventId != null) {
                lastEventId = eventId;
            }
            try {
                listener.onEvent(event.type(), event.data());
            } catch (RuntimeException e) {
                logger.warn("Failed to process event from signal-cli: {}", e.getMessage(), e);
            }
        }

        @Override
        public void onComplete(@Nullable Result result) {
            long delay;
            synchronized (lock) {
                if (!running || !request.equals(currentRequest)) {
                    return;
                }
                currentRequest = null;
                delay = reconnectDelaySeconds;
                reconnectDelaySeconds = Math.min(delay * 2, MAX_RECONNECT_DELAY_SECONDS);
                reconnectJob = scheduler.schedule(SignalCliEventStream.this::connect, delay, TimeUnit.SECONDS);
            }

            Response response = result == null ? null : result.getResponse();
            int status = response == null ? 0 : response.getStatus();
            Throwable failure = result == null ? null : result.getFailure();
            String reason;
            boolean configurationProblem = false;
            if (status != 0 && status != HttpStatus.OK_200) {
                reason = SignalCliRpcClient.describeHttpError(status);
                configurationProblem = status == HttpStatus.BAD_REQUEST_400 || status == HttpStatus.NOT_FOUND_404
                        || status == HttpStatus.MISDIRECTED_REQUEST_421;
            } else if (failure != null) {
                reason = "Connection to signal-cli daemon failed: " + failure.getMessage();
            } else {
                reason = "Connection closed by signal-cli daemon";
            }
            logger.debug("{}; reconnecting in {} s", reason, delay);
            listener.onDisconnected(reason, configurationProblem);
        }
    }
}
