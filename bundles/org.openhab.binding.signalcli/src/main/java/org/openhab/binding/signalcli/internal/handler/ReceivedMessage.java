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

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.signalcli.internal.api.SignalRecipient;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.DataMessage;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Envelope;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.GroupInfo;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.ReceiveEvent;

/**
 * A received text message.
 *
 * @param senderNumber phone number of the sender, if known
 * @param senderUuid ACI of the sender, if known
 * @param senderName profile or contact name of the sender, if known
 * @param groupId id of the group the message was sent to, or {@code null} for a direct message
 * @param timestamp timestamp of the message as set by the sender
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public record ReceivedMessage(@Nullable String senderNumber, @Nullable String senderUuid, @Nullable String senderName,
        @Nullable String groupId, String text, Instant timestamp) {

    /**
     * Extracts a text message from a {@code receive} event.
     *
     * @return the message, or {@code null} if the event does not contain a text message, e.g. receipts, typing
     *         indicators, sync messages of linked devices or messages that could not be decrypted
     */
    public static @Nullable ReceivedMessage from(ReceiveEvent event) {
        Envelope envelope = event.envelope();
        if (envelope == null) {
            return null;
        }
        DataMessage dataMessage = envelope.dataMessage();
        if (dataMessage == null) {
            return null;
        }
        String text = dataMessage.message();
        if (text == null || text.isEmpty()) {
            return null;
        }
        String senderNumber = envelope.sourceNumber();
        String senderUuid = envelope.sourceUuid();
        if (senderNumber == null && senderUuid == null) {
            return null;
        }
        GroupInfo groupInfo = dataMessage.groupInfo();
        String groupId = groupInfo == null ? null : groupInfo.groupId();
        return new ReceivedMessage(senderNumber, senderUuid, envelope.sourceName(), groupId, text,
                Instant.ofEpochMilli(envelope.timestamp()));
    }

    /**
     * @return the phone number of the sender, or its ACI if the number is not known
     */
    public String sender() {
        String number = senderNumber;
        if (number != null) {
            return number;
        }
        String uuid = senderUuid;
        return uuid == null ? "" : uuid;
    }

    /**
     * @return {@code true} if the message was sent directly (not in a group) by the given contact
     */
    public boolean isDirectMessageFrom(SignalRecipient.Individual contact) {
        return groupId == null && contact.matches(senderNumber, senderUuid);
    }

    /**
     * @return {@code true} if the message was sent to the group with the given id
     */
    public boolean isInGroup(String id) {
        return id.equals(groupId);
    }

    /**
     * @return the fields of this message for the payload of the {@code message-received} trigger
     */
    Map<String, Object> toEventPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sender", sender());
        String name = senderName;
        if (name != null) {
            payload.put("senderName", name);
        }
        String group = groupId;
        if (group != null) {
            payload.put("groupId", group);
        }
        payload.put("text", text);
        payload.put("timestamp", timestamp.toEpochMilli());
        return payload;
    }
}
