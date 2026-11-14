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
package org.openhab.binding.signalcli.internal.handler;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.HttpClient;
import org.openhab.binding.signalcli.internal.action.SignalCliAccountActions;
import org.openhab.binding.signalcli.internal.api.AttachmentLoader;
import org.openhab.binding.signalcli.internal.api.SignalCliEventStream;
import org.openhab.binding.signalcli.internal.api.SignalCliException;
import org.openhab.binding.signalcli.internal.api.SignalCliRpcClient;
import org.openhab.binding.signalcli.internal.api.SignalRecipient;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Contact;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Group;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.ReceiveEvent;
import org.openhab.binding.signalcli.internal.config.SignalCliAccountConfiguration;
import org.openhab.binding.signalcli.internal.discovery.SignalCliDiscoveryService;
import org.openhab.core.thing.Bridge;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.binding.BaseBridgeHandler;
import org.openhab.core.thing.binding.ThingHandlerService;
import org.openhab.core.types.Command;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

/**
 * Bridge handler for a Signal account served by a signal-cli daemon in HTTP mode.
 * <p>
 * Messages are sent via the JSON-RPC endpoint and received via the Server-Sent Events endpoint. The status of the
 * bridge follows the state of the event stream, as it is the only permanent connection to the daemon.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class SignalCliAccountHandler extends BaseBridgeHandler {

    private static final String EVENT_TYPE_RECEIVE = "receive";

    private final Logger logger = LoggerFactory.getLogger(SignalCliAccountHandler.class);

    private final HttpClient httpClient;
    private final AttachmentLoader attachmentLoader;
    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();

    /** Incremented on every (re)initialization and disposal, so callbacks of an old event stream are ignored. */
    private final AtomicInteger generation = new AtomicInteger();

    private volatile Duration maxMessageAge = Duration.ZERO;
    private volatile @Nullable SignalCliRpcClient rpcClient;
    private @Nullable SignalCliEventStream eventStream;

    public SignalCliAccountHandler(Bridge bridge, HttpClient httpClient) {
        super(bridge);
        this.httpClient = httpClient;
        this.attachmentLoader = new AttachmentLoader(httpClient);
    }

    @Override
    public void initialize() {
        SignalCliAccountConfiguration config = getConfigAs(SignalCliAccountConfiguration.class);
        URI baseUri = parseBaseUri(config.url);
        if (baseUri == null) {
            updateStatus(ThingStatusDetail.CONFIGURATION_ERROR, "@text/offline.invalid-url");
            return;
        }
        String account = config.account.isBlank() ? null : config.account.trim();
        String authorization = basicAuthorization(config.username, config.password);

        maxMessageAge = Duration.ofSeconds(Math.max(0, config.maxMessageAge));

        int currentGeneration = generation.incrementAndGet();
        rpcClient = new SignalCliRpcClient(httpClient, gson, baseUri, account, authorization);
        SignalCliEventStream stream = new SignalCliEventStream(httpClient, baseUri, account, authorization, scheduler,
                new EventStreamListener(currentGeneration));
        eventStream = stream;
        updateStatus(ThingStatus.UNKNOWN);
        stream.start();
    }

    @Override
    public void dispose() {
        generation.incrementAndGet();
        SignalCliEventStream stream = eventStream;
        eventStream = null;
        rpcClient = null;
        if (stream != null) {
            stream.stop();
        }
    }

    @Override
    public void handleCommand(ChannelUID channelUID, Command command) {
        // all channels of the bridge are read-only and updated when a message is received
    }

    @Override
    public Collection<Class<? extends ThingHandlerService>> getServices() {
        return List.of(SignalCliAccountActions.class, SignalCliDiscoveryService.class);
    }

    /**
     * Sends a message. Attachments are loaded by openHAB and passed inline to signal-cli.
     *
     * @param attachments {@code http(s)} URLs, local file paths or data URIs
     */
    public void sendMessage(SignalRecipient recipient, String message, List<String> attachments)
            throws SignalCliException, IOException, InterruptedException {
        SignalCliRpcClient client = getRpcClient();
        List<String> dataUris = new ArrayList<>(attachments.size());
        for (String attachment : attachments) {
            dataUris.add(attachmentLoader.toDataUri(attachment));
        }
        client.sendMessage(recipient, message, dataUris);
    }

    public List<Contact> listContacts() throws SignalCliException, InterruptedException {
        return getRpcClient().listContacts();
    }

    public List<Group> listGroups() throws SignalCliException, InterruptedException {
        return getRpcClient().listGroups();
    }

    private SignalCliRpcClient getRpcClient() throws SignalCliException {
        SignalCliRpcClient client = rpcClient;
        if (client == null) {
            throw new SignalCliException("Account " + getThing().getUID() + " is not initialized", null);
        }
        return client;
    }

    /**
     * @return the base URI with a trailing slash, so the endpoint paths can be resolved relative to it (which keeps
     *         a path prefix of a reverse proxy), or {@code null} if the URL is invalid
     */
    static @Nullable URI parseBaseUri(String url) {
        String trimmed = url.trim();
        if (!trimmed.endsWith("/")) {
            trimmed += "/";
        }
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme();
            // credentials in the URL are rejected, as URLs are logged and shown in the UI
            if (scheme == null || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null
                    || !List.of("http", "https").contains(scheme.toLowerCase(Locale.ROOT))) {
                return null;
            }
            return uri;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /**
     * @return the value of the {@code Authorization} header for HTTP Basic authentication, or {@code null} if no
     *         user name is configured
     */
    static @Nullable String basicAuthorization(String username, String password) {
        if (username.isBlank()) {
            return null;
        }
        String credentials = username.trim() + ":" + password;
        return "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }

    private void onEvent(String type, String data) {
        if (!EVENT_TYPE_RECEIVE.equals(type)) {
            logger.trace("Ignoring event of type {}", type);
            return;
        }
        ReceiveEvent event;
        try {
            event = gson.fromJson(data, ReceiveEvent.class);
        } catch (JsonParseException e) {
            logger.debug("Ignoring invalid event from signal-cli: {}", e.getMessage());
            return;
        }
        if (event == null) {
            return;
        }
        if (event.exception() != null) {
            // e.g. a message that could not be decrypted; the details are only relevant for analyzing signal-cli
            logger.debug("signal-cli reported an error for a received message: {}", event.exception());
        }
        ReceivedMessage message = ReceivedMessage.from(event);
        if (message == null) {
            return;
        }
        if (message.isOlderThan(maxMessageAge, Instant.now())) {
            // e.g. queued while signal-cli or openHAB was not running; acting on it now could be dangerous
            logger.debug("Ignoring message received by the Signal server at {}, as it is older than {} s",
                    message.serverTimestamp(), maxMessageAge.toSeconds());
            return;
        }
        ReceivedMessagePublisher.publish(message, gson, this::updateState, this::triggerChannel);
        for (Thing child : getThing().getThings()) {
            if (child.getHandler() instanceof SignalCliRecipientHandler handler) {
                handler.onMessageReceived(message);
            }
        }
    }

    private class EventStreamListener implements SignalCliEventStream.Listener {

        private final int listenerGeneration;

        EventStreamListener(int listenerGeneration) {
            this.listenerGeneration = listenerGeneration;
        }

        private boolean isActive() {
            return generation.get() == listenerGeneration;
        }

        @Override
        public void onConnected() {
            if (isActive()) {
                updateStatus(ThingStatus.ONLINE);
            }
        }

        @Override
        public void onEvent(String type, String data) {
            if (isActive()) {
                SignalCliAccountHandler.this.onEvent(type, data);
            }
        }

        @Override
        public void onDisconnected(String reason, boolean configurationProblem) {
            if (isActive()) {
                updateStatus(configurationProblem ? ThingStatusDetail.CONFIGURATION_ERROR
                        : ThingStatusDetail.COMMUNICATION_ERROR, reason);
            }
        }
    }
}
