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

import java.util.List;

import com.google.gson.annotations.SerializedName;

/**
 * Data transfer objects of the REST API of the signal-cli-rest-api container
 * (<a href="https://github.com/bbernhard/signal-cli-rest-api">bbernhard/signal-cli-rest-api</a>).
 * <p>
 * Received messages are passed through unchanged in the format of signal-cli, see {@link SignalCliDto}.
 *
 * @author Max Mustermann - Initial contribution
 */
public class RestApiDto {

    /** Result of {@code GET /v1/about}; {@code mode} is {@code normal}, {@code native} or {@code json-rpc}. */
    public record About(String mode, String version) {
    }

    /** Request of {@code POST /v2/send}. */
    public record SendRequest(String number, List<String> recipients, String message,
            @SerializedName("base64_attachments") List<String> base64Attachments) {
    }

    /** Entry of the result of {@code POST /v2/send}, one per request to signal-cli. */
    public record SendResponse(String timestamp, SendErrors errors) {
    }

    public record SendErrors(List<SendError> recipients) {
    }

    /** Recipient a message could not be sent to; {@code reason} is e.g. {@code UNREGISTERED_FAILURE}. */
    public record SendError(String number, String uuid, String username, String reason) {
    }

    /** Body of an error response, also sent over the receive WebSocket. */
    public record Error(String error) {
    }

    /** Entry of {@code GET /v1/contacts/{number}}. */
    public record Contact(String number, String uuid, String username, String name,
            @SerializedName("profile_name") String profileName, ContactProfile profile, boolean blocked) {
    }

    public record ContactProfile(@SerializedName("given_name") String givenName,
            @SerializedName("lastname") String familyName) {
    }

    /**
     * Entry of {@code GET /v1/groups/{number}}; {@code id} is the group id of the REST API, {@code internalId} the
     * group id of signal-cli.
     */
    public record Group(String id, @SerializedName("internal_id") String internalId, String name, boolean member,
            boolean blocked) {
    }
}
