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
package org.openhab.binding.signalcli.internal.api.dto;

import java.util.Map;

import com.google.gson.JsonElement;

/**
 * DTOs of the signal-cli JSON-RPC API as described in {@code signal-cli-jsonrpc(5)}.
 * Only the fields used by the binding are mapped; all fields may be missing in a response.
 *
 * @author Max Mustermann - Initial contribution
 */
public class SignalCliDto {

    public record JsonRpcRequest(String jsonrpc, String method, Map<String, Object> params, String id) {
    }

    public record JsonRpcResponse(JsonElement result, JsonRpcError error, String id) {
    }

    public record JsonRpcError(int code, String message, JsonElement data) {
    }

    /** Payload of a {@code receive} event of the {@code /api/v1/events} stream. */
    public record ReceiveEvent(String account, Envelope envelope, JsonElement exception) {
    }

    public record Envelope(String sourceNumber, String sourceUuid, String sourceName, long timestamp,
            long serverReceivedTimestamp, DataMessage dataMessage, SyncMessage syncMessage) {
    }

    /** Message of another device of the own account, e.g. the transcript of a message sent there. */
    public record SyncMessage(SentMessage sentMessage) {
    }

    /** A message sent by another device of the own account; signal-cli inlines the fields of the data message. */
    public record SentMessage(String destinationNumber, String destinationUuid, long timestamp, String message,
            GroupInfo groupInfo) {
    }

    public record DataMessage(long timestamp, String message, GroupInfo groupInfo) {
    }

    public record GroupInfo(String groupId, String groupName) {
    }

    /** Entry of the {@code listContacts} result. */
    public record Contact(String number, String uuid, String username, String name, Profile profile, boolean isBlocked,
            boolean unregistered) {
    }

    public record Profile(String givenName, String familyName) {
    }

    /** Entry of the {@code listGroups} result. */
    public record Group(String id, String name, boolean isMember, boolean isBlocked) {
    }
}
