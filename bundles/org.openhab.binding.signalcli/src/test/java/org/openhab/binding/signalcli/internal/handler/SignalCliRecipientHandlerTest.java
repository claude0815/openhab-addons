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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.openhab.binding.signalcli.internal.SignalCliBindingConstants.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.openhab.binding.signalcli.internal.api.SignalRecipient;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.library.types.StringType;
import org.openhab.core.thing.Bridge;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.ThingStatusInfo;
import org.openhab.core.thing.ThingTypeUID;
import org.openhab.core.thing.ThingUID;
import org.openhab.core.thing.binding.ThingHandlerCallback;
import org.openhab.core.types.RefreshType;
import org.openhab.core.types.UnDefType;

/**
 * Tests for {@link SignalCliRecipientHandler}.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
class SignalCliRecipientHandlerTest {

    private static final ThingUID BRIDGE_UID = new ThingUID(THING_TYPE_ACCOUNT, "home");

    private final ThingHandlerCallback callback = mock(ThingHandlerCallback.class);
    private final SignalCliAccountHandler accountHandler = mock(SignalCliAccountHandler.class);

    private SignalCliRecipientHandler createHandler(ThingTypeUID type, String parameter, String value,
            ThingStatus bridgeStatus) {
        ThingUID thingUID = new ThingUID(type, BRIDGE_UID, "test");
        Thing thing = mock(Thing.class);
        when(thing.getUID()).thenReturn(thingUID);
        when(thing.getThingTypeUID()).thenReturn(type);
        when(thing.getBridgeUID()).thenReturn(BRIDGE_UID);
        when(thing.getConfiguration()).thenReturn(new Configuration(Map.of(parameter, value)));

        Bridge bridge = mock(Bridge.class);
        when(bridge.getHandler()).thenReturn(accountHandler);
        when(bridge.getStatus()).thenReturn(bridgeStatus);
        when(callback.getBridge(BRIDGE_UID)).thenReturn(bridge);

        SignalCliRecipientHandler handler = new SignalCliRecipientHandler(thing);
        handler.setCallback(callback);
        handler.initialize();
        return handler;
    }

    private ThingStatusInfo lastStatus() {
        ArgumentCaptor<ThingStatusInfo> captor = ArgumentCaptor.forClass(ThingStatusInfo.class);
        verify(callback, atLeastOnce()).statusUpdated(any(), captor.capture());
        return captor.getValue();
    }

    @Test
    void isOnlineIfBridgeIsOnline() {
        createHandler(THING_TYPE_CONTACT, CONFIG_RECIPIENT, "+33", ThingStatus.ONLINE);

        assertEquals(ThingStatus.ONLINE, lastStatus().getStatus());
    }

    @Test
    void followsOfflineBridge() {
        createHandler(THING_TYPE_GROUP, CONFIG_GROUP_ID, "abc=", ThingStatus.OFFLINE);

        assertEquals(ThingStatusDetail.BRIDGE_OFFLINE, lastStatus().getStatusDetail());
    }

    @Test
    void missingRecipientIsConfigurationError() {
        createHandler(THING_TYPE_CONTACT, CONFIG_RECIPIENT, " ", ThingStatus.ONLINE);

        assertEquals(ThingStatusDetail.CONFIGURATION_ERROR, lastStatus().getStatusDetail());
    }

    @Test
    void sendCommandSendsMessageToContact() throws Exception {
        SignalCliRecipientHandler handler = createHandler(THING_TYPE_CONTACT, CONFIG_RECIPIENT, "+33",
                ThingStatus.ONLINE);
        ChannelUID channel = new ChannelUID(handler.getThing().getUID(), CHANNEL_SEND);

        handler.handleCommand(channel, RefreshType.REFRESH);
        handler.handleCommand(channel, new StringType("Hallo"));

        verify(accountHandler, timeout(10_000)).sendMessage(new SignalRecipient.Individual("+33"), "Hallo", List.of());
        verifyNoMoreInteractions(accountHandler);
    }

    @Test
    void publishesOnlyMessagesOfOwnGroup() {
        SignalCliRecipientHandler handler = createHandler(THING_TYPE_GROUP, CONFIG_GROUP_ID, "abc=",
                ThingStatus.ONLINE);
        ChannelUID textChannel = new ChannelUID(handler.getThing().getUID(), CHANNEL_LAST_MESSAGE_TEXT);
        ChannelUID nameChannel = new ChannelUID(handler.getThing().getUID(), CHANNEL_LAST_MESSAGE_SENDER_NAME);
        ChannelUID triggerChannel = new ChannelUID(handler.getThing().getUID(), CHANNEL_MESSAGE_RECEIVED);

        handler.onMessageReceived(
                new ReceivedMessage("+33", null, null, "other=", "elsewhere", Instant.EPOCH, Instant.EPOCH));
        handler.onMessageReceived(new ReceivedMessage("+33", null, null, null, "direct", Instant.EPOCH, Instant.EPOCH));
        handler.onMessageReceived(
                new ReceivedMessage("+33", null, null, "abc=", "for us", Instant.EPOCH, Instant.EPOCH));

        verify(callback).stateUpdated(textChannel, new StringType("for us"));
        verify(callback, never()).stateUpdated(textChannel, new StringType("elsewhere"));
        verify(callback, never()).stateUpdated(textChannel, new StringType("direct"));
        verify(callback).stateUpdated(nameChannel, UnDefType.UNDEF);
        verify(callback).channelTriggered(any(), eq(triggerChannel),
                eq("{\"sender\":\"+33\",\"groupId\":\"abc=\",\"text\":\"for us\",\"timestamp\":0}"));
    }
}
