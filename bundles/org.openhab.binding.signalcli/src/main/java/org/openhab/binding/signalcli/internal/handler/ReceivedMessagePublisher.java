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

import java.util.function.BiConsumer;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.library.types.DateTimeType;
import org.openhab.core.library.types.StringType;
import org.openhab.core.types.State;
import org.openhab.core.types.UnDefType;

import com.google.gson.Gson;

/**
 * Publishes a {@link ReceivedMessage} to the {@code last-message-*} and {@code message-received} channels, which
 * the account, contact and group things have in common.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
final class ReceivedMessagePublisher {

    private ReceivedMessagePublisher() {
    }

    static void publish(ReceivedMessage message, Gson gson, BiConsumer<String, State> updateState,
            BiConsumer<String, String> triggerChannel) {
        updateState.accept(CHANNEL_LAST_MESSAGE_TEXT, new StringType(message.text()));
        updateState.accept(CHANNEL_LAST_MESSAGE_SENDER, new StringType(message.sender()));
        updateState.accept(CHANNEL_LAST_MESSAGE_SENDER_NAME, toState(message.senderName()));
        updateState.accept(CHANNEL_LAST_MESSAGE_GROUP, toState(message.groupId()));
        updateState.accept(CHANNEL_LAST_MESSAGE_TIMESTAMP, new DateTimeType(message.timestamp()));
        triggerChannel.accept(CHANNEL_MESSAGE_RECEIVED, gson.toJson(message.toEventPayload()));
    }

    private static State toState(@Nullable String value) {
        return value == null ? UnDefType.UNDEF : new StringType(value);
    }
}
