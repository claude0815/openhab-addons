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

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.openhab.binding.signalcli.internal.api.SignalRecipient;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.ReceiveEvent;

import com.google.gson.Gson;

/**
 * Tests for {@link ReceivedMessage}, using events in the format sent by signal-cli.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
class ReceivedMessageTest {

    private final Gson gson = new Gson();

    private @Nullable ReceivedMessage parse(String json) {
        ReceiveEvent event = gson.fromJson(json, ReceiveEvent.class);
        assertNotNull(event);
        return ReceivedMessage.from(event);
    }

    @Test
    void parsesDirectMessage() {
        ReceivedMessage message = parse("""
                {"account":"+4911","envelope":{"source":"+33123456789","sourceNumber":"+33123456789",\
                "sourceUuid":"11111111-1111-4111-8111-111111111111","sourceName":"Alice","sourceDevice":1,\
                "timestamp":1631458508784,"serverReceivedTimestamp":1631458509000,\
                "dataMessage":{"timestamp":1631458508784,"message":"foobar",\
                "expiresInSeconds":0,"viewOnce":false,"mentions":[],"attachments":[],"contacts":[]}}}
                """);

        assertEquals(new ReceivedMessage("+33123456789", "11111111-1111-4111-8111-111111111111", "Alice", null,
                "foobar", Instant.ofEpochMilli(1631458508784L), Instant.ofEpochMilli(1631458509000L)), message);
    }

    @Test
    void parsesGroupMessage() {
        ReceivedMessage message = parse("""
                {"account":"+4911","envelope":{"sourceNumber":null,"sourceUuid":"11111111-1111-4111-8111-111111111111",\
                "timestamp":5,"dataMessage":{"timestamp":5,"message":"hi","groupInfo":{"groupId":"Pmpi+EfP=",\
                "groupName":"Family","revision":3,"type":"DELIVER"}}}}
                """);

        assertNotNull(message);
        assertEquals("Pmpi+EfP=", message.groupId());
        assertEquals("11111111-1111-4111-8111-111111111111", message.sender());
        assertTrue(message.isInGroup("Pmpi+EfP="));
        assertFalse(
                message.isDirectMessageFrom(new SignalRecipient.Individual("11111111-1111-4111-8111-111111111111")));
    }

    @Test
    void ignoresEventsWithoutText() {
        assertNull(parse("""
                {"account":"+4911","envelope":{"sourceNumber":"+33","timestamp":5,\
                "receiptMessage":{"when":5,"isDelivery":true,"isRead":false,"timestamps":[4]}}}
                """));
        assertNull(parse("""
                {"account":"+4911","envelope":{"sourceNumber":"+33","timestamp":5,\
                "syncMessage":{"sentMessage":{"destinationNumber":"+44","timestamp":5,"message":"from my phone"}}}}
                """));
        assertNull(parse("""
                {"account":"+4911","envelope":{"sourceNumber":"+33","timestamp":5,\
                "dataMessage":{"timestamp":5,"message":null,"attachments":[{"contentType":"image/jpeg"}]}}}
                """));
        assertNull(parse("""
                {"account":"+4911","exception":{"message":"decryption failed","type":"ProtocolException"}}
                """));
    }

    @Test
    void acceptsNoteToSelfWrittenOnAnotherDevice() {
        ReceivedMessage message = parse(
                """
                        {"account":"+4911","envelope":{"sourceNumber":"+4911","sourceUuid":"22222222-2222-4222-8222-222222222222",\
                        "sourceDevice":1,"timestamp":5,"serverReceivedTimestamp":6,"syncMessage":{"sentMessage":\
                        {"destinationNumber":"+4911","destinationUuid":"22222222-2222-4222-8222-222222222222","timestamp":5,\
                        "message":"garage status"}}}}
                        """);

        assertNotNull(message);
        assertEquals("garage status", message.text());
        assertEquals("+4911", message.sender());
        assertTrue(message.isDirectMessageFrom(new SignalRecipient.Individual("+4911")));
    }

    @Test
    void ignoresMessagesSentToOthersFromAnotherDevice() {
        assertNull(
                parse("""
                        {"account":"+4911","envelope":{"sourceNumber":"+4911","sourceUuid":"22222222-2222-4222-8222-222222222222",\
                        "timestamp":5,"syncMessage":{"sentMessage":{"destinationNumber":"+44",\
                        "destinationUuid":"33333333-3333-4333-8333-333333333333","timestamp":5,"message":"private"}}}}
                        """));
        assertNull(
                parse("""
                        {"account":"+4911","envelope":{"sourceNumber":"+4911","sourceUuid":"22222222-2222-4222-8222-222222222222",\
                        "timestamp":5,"syncMessage":{"sentMessage":{"destinationNumber":null,"destinationUuid":null,"timestamp":5,\
                        "message":"to a group","groupInfo":{"groupId":"abc=","type":"DELIVER"}}}}}
                        """));
    }

    @Test
    void serverTimestampFallsBackToSenderTimestamp() {
        ReceivedMessage message = parse("""
                {"envelope":{"sourceNumber":"+33","timestamp":5,"dataMessage":{"timestamp":5,"message":"x"}}}
                """);

        assertNotNull(message);
        assertEquals(Instant.ofEpochMilli(5), message.serverTimestamp());
    }

    @Test
    void detectsOutdatedMessages() {
        Instant received = Instant.parse("2026-01-01T12:00:00Z");
        // the sender claims a current time, but the server timestamp counts
        ReceivedMessage message = new ReceivedMessage("+33", null, null, null, "x", received.plusSeconds(3600),
                received);

        assertFalse(message.isOlderThan(Duration.ofSeconds(300), received.plusSeconds(300)));
        assertTrue(message.isOlderThan(Duration.ofSeconds(300), received.plusSeconds(301)));
        assertFalse(message.isOlderThan(Duration.ZERO, received.plusSeconds(1_000_000)));
        assertFalse(message.isOlderThan(Duration.ofSeconds(300), received.minusSeconds(60)));
    }

    @Test
    void matchesDirectMessageByNumberOrAci() {
        ReceivedMessage message = new ReceivedMessage("+33", "11111111-1111-4111-8111-111111111111", null, null, "x",
                Instant.EPOCH, Instant.EPOCH);

        assertTrue(message.isDirectMessageFrom(new SignalRecipient.Individual("+33")));
        assertTrue(message.isDirectMessageFrom(
                new SignalRecipient.Individual("11111111-1111-4111-8111-111111111111".toUpperCase(Locale.ROOT))));
        assertFalse(message.isDirectMessageFrom(new SignalRecipient.Individual("+34")));
    }

    @Test
    void eventPayloadOmitsUnknownFields() {
        ReceivedMessage message = new ReceivedMessage("+33", null, null, null, "x", Instant.ofEpochMilli(7),
                Instant.ofEpochMilli(9));

        assertEquals(Map.of("sender", "+33", "text", "x", "timestamp", 7L), message.toEventPayload());
    }
}
