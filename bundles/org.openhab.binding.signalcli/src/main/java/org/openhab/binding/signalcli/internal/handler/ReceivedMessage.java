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

import java.time.Duration;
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
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.SentMessage;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.SyncMessage;

/**
 * A received text message.
 *
 * @param senderNumber phone number of the sender, if known
 * @param senderUuid ACI of the sender, if known
 * @param senderName profile or contact name of the sender, if known
 * @param groupId id of the group the message was sent to, or {@code null} for a direct message
 * @param timestamp timestamp of the message as set by the device of the sender
 * @param serverTimestamp time the Signal server received the message; unlike {@code timestamp} it cannot be chosen
 *            by the sender
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public record ReceivedMessage(@Nullable String senderNumber, @Nullable String senderUuid, @Nullable String senderName,
        @Nullable String groupId, String text, Instant timestamp, Instant serverTimestamp) {

    /**
     * Extracts a text message from a {@code receive} event.
     *
     * A message written on another device of the own account is only accepted if it was sent to the own account
     * ("Note to Self"). This allows to send commands from the own phone when signal-cli is a linked device, while
     * messages the user writes to other people stay private.
     *
     * @return the message, or {@code null} if the event does not contain a text message, e.g. receipts, typing
     *         indicators, messages sent to others from another device or messages that could not be decrypted
     */
    public static @Nullable ReceivedMessage from(ReceiveEvent event) {
        Envelope envelope = event.envelope();
        if (envelope == null) {
            return null;
        }
        String senderNumber = envelope.sourceNumber();
        String senderUuid = envelope.sourceUuid();
        if (senderNumber == null && senderUuid == null) {
            return null;
        }

        String text;
        GroupInfo groupInfo;
        DataMessage dataMessage = envelope.dataMessage();
        SyncMessage syncMessage = envelope.syncMessage();
        SentMessage sentMessage = syncMessage == null ? null : syncMessage.sentMessage();
        if (dataMessage != null) {
            text = dataMessage.message();
            groupInfo = dataMessage.groupInfo();
        } else if (sentMessage != null && isNoteToSelf(envelope, sentMessage)) {
            text = sentMessage.message();
            groupInfo = null;
        } else {
            return null;
        }
        if (text == null || text.isEmpty()) {
            return null;
        }

        String groupId = groupInfo == null ? null : groupInfo.groupId();
        Instant timestamp = Instant.ofEpochMilli(envelope.timestamp());
        long serverTimestamp = envelope.serverReceivedTimestamp();
        return new ReceivedMessage(senderNumber, senderUuid, envelope.sourceName(), groupId, text, timestamp,
                serverTimestamp > 0 ? Instant.ofEpochMilli(serverTimestamp) : timestamp);
    }

    /**
     * The source of a sync message is the own account, so a "Note to Self" has the same source and destination.
     */
    private static boolean isNoteToSelf(Envelope envelope, SentMessage sentMessage) {
        if (sentMessage.groupInfo() != null) {
            return false;
        }
        String destinationUuid = sentMessage.destinationUuid();
        if (destinationUuid != null) {
            return destinationUuid.equalsIgnoreCase(envelope.sourceUuid());
        }
        String destinationNumber = sentMessage.destinationNumber();
        return destinationNumber != null && destinationNumber.equals(envelope.sourceNumber());
    }

    /**
     * @return {@code true} if the Signal server received the message longer ago than the given maximum age; a
     *         maximum age of zero disables the check
     */
    public boolean isOlderThan(Duration maxAge, Instant now) {
        return !maxAge.isZero() && serverTimestamp.plus(maxAge).isBefore(now);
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
