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

import static org.openhab.binding.signalcli.internal.SignalCliBindingConstants.*;

import java.io.IOException;
import java.util.Collection;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.signalcli.internal.action.SignalCliRecipientActions;
import org.openhab.binding.signalcli.internal.api.RestApiClient;
import org.openhab.binding.signalcli.internal.api.SignalCliException;
import org.openhab.binding.signalcli.internal.api.SignalRecipient;
import org.openhab.binding.signalcli.internal.config.SignalCliContactConfiguration;
import org.openhab.binding.signalcli.internal.config.SignalCliGroupConfiguration;
import org.openhab.core.thing.Bridge;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.ThingStatusInfo;
import org.openhab.core.thing.binding.BaseThingHandler;
import org.openhab.core.thing.binding.ThingHandlerService;
import org.openhab.core.types.Command;
import org.openhab.core.types.RefreshType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/**
 * Handler for a {@code contact} or {@code group} thing, i.e. a conversation of the account bridge.
 * <p>
 * Text sent to the {@code send} channel is sent to the conversation; received messages of the conversation are
 * published to the {@code last-message-*} and {@code message-received} channels.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class SignalCliRecipientHandler extends BaseThingHandler {

    private final Logger logger = LoggerFactory.getLogger(SignalCliRecipientHandler.class);
    private final Gson gson = new GsonBuilder().disableHtmlEscaping().create();

    private volatile @Nullable SignalRecipient recipient;

    public SignalCliRecipientHandler(Thing thing) {
        super(thing);
    }

    @Override
    public void initialize() {
        SignalRecipient configuredRecipient = createRecipient();
        if (configuredRecipient == null) {
            recipient = null;
            updateStatus(ThingStatusDetail.CONFIGURATION_ERROR,
                    THING_TYPE_GROUP.equals(getThing().getThingTypeUID()) ? "@text/offline.missing-group-id"
                            : "@text/offline.missing-recipient");
            return;
        }
        recipient = configuredRecipient;
        updateStatusFromBridge(getBridge());
    }

    private @Nullable SignalRecipient createRecipient() {
        if (THING_TYPE_GROUP.equals(getThing().getThingTypeUID())) {
            String groupId = getConfigAs(SignalCliGroupConfiguration.class).groupId.trim();
            // the group id of signal-cli-rest-api ("group." followed by the base64 encoded group id) is accepted too
            return groupId.isEmpty() ? null : new SignalRecipient.Group(RestApiClient.toSignalCliGroupId(groupId));
        }
        String identifier = getConfigAs(SignalCliContactConfiguration.class).recipient.trim();
        return identifier.isEmpty() ? null : new SignalRecipient.Individual(identifier);
    }

    @Override
    public void bridgeStatusChanged(ThingStatusInfo bridgeStatusInfo) {
        if (recipient != null) {
            updateStatusFromBridge(getBridge());
        }
    }

    private void updateStatusFromBridge(@Nullable Bridge bridge) {
        if (bridge == null || !(bridge.getHandler() instanceof SignalCliAccountHandler)) {
            updateStatus(ThingStatusDetail.CONFIGURATION_ERROR, "@text/offline.no-bridge");
        } else if (bridge.getStatus() == ThingStatus.ONLINE) {
            updateStatus(ThingStatus.ONLINE);
        } else {
            updateStatus(ThingStatusDetail.BRIDGE_OFFLINE);
        }
    }

    @Override
    public void handleCommand(ChannelUID channelUID, Command command) {
        if (command instanceof RefreshType || !CHANNEL_SEND.equals(channelUID.getId())) {
            // received messages are pushed by the daemon, there is nothing to refresh
            return;
        }
        String text = command.toFullString();
        if (text.isEmpty()) {
            return;
        }
        // sending blocks until signal-cli has delivered the message to the Signal servers
        scheduler.execute(() -> {
            try {
                sendMessage(text, List.of());
            } catch (SignalCliException | IOException e) {
                logger.warn("Failed to send Signal message from {}: {}", channelUID, e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    @Override
    public Collection<Class<? extends ThingHandlerService>> getServices() {
        return List.of(SignalCliRecipientActions.class);
    }

    /**
     * Sends a message to this contact or group.
     *
     * @param attachments {@code http(s)} URLs, local file paths or data URIs
     */
    public void sendMessage(String message, List<String> attachments)
            throws SignalCliException, IOException, InterruptedException {
        SignalRecipient localRecipient = recipient;
        if (localRecipient == null) {
            throw new SignalCliException("Thing " + getThing().getUID() + " is not configured", null);
        }
        getAccountHandler().sendMessage(localRecipient, message, attachments);
    }

    private SignalCliAccountHandler getAccountHandler() throws SignalCliException {
        Bridge bridge = getBridge();
        if (bridge != null && bridge.getHandler() instanceof SignalCliAccountHandler handler) {
            return handler;
        }
        throw new SignalCliException("Thing " + getThing().getUID() + " has no account bridge", null);
    }

    /**
     * Called by the account bridge for every received message; publishes those belonging to this conversation.
     */
    void onMessageReceived(ReceivedMessage message) {
        SignalRecipient localRecipient = recipient;
        boolean matches = switch (localRecipient) {
            case SignalRecipient.Individual individual -> message.isDirectMessageFrom(individual);
            case SignalRecipient.Group group -> message.isInGroup(group.groupId());
            case SignalRecipient.NoteToSelf() -> false;
            case null -> false;
        };
        if (matches) {
            ReceivedMessagePublisher.publish(message, gson, this::updateState, this::triggerChannel);
        }
    }
}
