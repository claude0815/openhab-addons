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
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.CompletableResponseListener;
import org.eclipse.jetty.client.ContentResponse;
import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.client.StringRequestContent;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.http.HttpMethod;
import org.eclipse.jetty.http.HttpStatus;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Contact;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Group;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.JsonRpcError;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.JsonRpcRequest;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.JsonRpcResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

/**
 * Client for the JSON-RPC endpoint {@code /api/v1/rpc} of a signal-cli daemon started with {@code --http}.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class SignalCliRpcClient {

    public static final String RPC_PATH = "api/v1/rpc";

    // Sending can take a while, e.g. for large attachments or when signal-cli has to fetch pre-keys first
    private static final long REQUEST_TIMEOUT_SECONDS = 60;
    /** The list of groups contains all members of all groups, so it can exceed Jetty's default limit of 2 MiB. */
    private static final int MAX_RESPONSE_SIZE = 16 * 1024 * 1024;

    private final Logger logger = LoggerFactory.getLogger(SignalCliRpcClient.class);

    private final HttpClient httpClient;
    private final Gson gson;
    private final URI rpcUri;
    private final @Nullable String account;
    private final @Nullable String authorization;
    private final AtomicLong requestId = new AtomicLong();

    /**
     * @param baseUri base URI of the daemon ending with a slash, e.g. {@code http://localhost:8080/}
     * @param account account to address in multi-account mode, or {@code null} for a single-account daemon
     * @param authorization value of the {@code Authorization} header, or {@code null} to send none
     */
    public SignalCliRpcClient(HttpClient httpClient, Gson gson, URI baseUri, @Nullable String account,
            @Nullable String authorization) {
        this.httpClient = httpClient;
        this.gson = gson;
        this.rpcUri = baseUri.resolve(RPC_PATH);
        this.account = account;
        this.authorization = authorization;
    }

    /**
     * Sends a text message, optionally with attachments.
     *
     * @param attachments attachments as RFC 2397 data URIs
     * @return the timestamp of the sent message, which identifies it within the conversation
     */
    public long sendMessage(SignalRecipient recipient, String message, List<String> attachments)
            throws SignalCliException, InterruptedException {
        Map<String, Object> params = new HashMap<>();
        recipient.addTo(params);
        params.put("message", message);
        if (!attachments.isEmpty()) {
            params.put("attachments", attachments);
        }
        JsonElement result = call("send", params);
        try {
            return result.getAsJsonObject().get("timestamp").getAsLong();
        } catch (RuntimeException e) {
            // the message was accepted by the daemon, only the timestamp is unknown
            logger.debug("Unexpected send result: {}", result);
            return 0;
        }
    }

    public List<Contact> listContacts() throws SignalCliException, InterruptedException {
        return parse(call("listContacts", new HashMap<>()), new TypeToken<List<Contact>>() {
        });
    }

    public List<Group> listGroups() throws SignalCliException, InterruptedException {
        return parse(call("listGroups", new HashMap<>()), new TypeToken<List<Group>>() {
        });
    }

    /**
     * Performs a JSON-RPC call and returns its result.
     *
     * @throws SignalCliException if the daemon cannot be reached or responds with an error
     */
    JsonElement call(String method, Map<String, Object> params) throws SignalCliException, InterruptedException {
        String localAccount = account;
        if (localAccount != null) {
            params.put("account", localAccount);
        }
        String id = Long.toString(requestId.incrementAndGet());
        String body = gson.toJson(new JsonRpcRequest("2.0", method, params, id));

        // redirects are not followed, so the request body and credentials are only sent to the configured host
        Request request = httpClient.newRequest(rpcUri).method(HttpMethod.POST).followRedirects(false)
                .headers(h -> h.put(HttpHeader.ACCEPT, "application/json"))
                .body(new StringRequestContent("application/json", body, StandardCharsets.UTF_8))
                .timeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        String localAuthorization = authorization;
        if (localAuthorization != null) {
            request.headers(h -> h.put(HttpHeader.AUTHORIZATION, localAuthorization));
        }
        CompletableFuture<ContentResponse> future = new CompletableResponseListener(request, MAX_RESPONSE_SIZE).send();
        ContentResponse response;
        try {
            response = future.get(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            request.abort(e);
            throw e;
        } catch (TimeoutException e) {
            request.abort(e);
            throw new SignalCliException("Timeout waiting for signal-cli daemon", e);
        } catch (ExecutionException e) {
            Throwable cause = Objects.requireNonNullElse(e.getCause(), e);
            throw new SignalCliException("signal-cli daemon not reachable: " + cause.getMessage(), cause);
        }

        int status = response.getStatus();
        if (status != HttpStatus.OK_200) {
            throw new SignalCliException(describeHttpError(status), null);
        }

        JsonRpcResponse rpcResponse;
        try {
            rpcResponse = gson.fromJson(response.getContentAsString(), JsonRpcResponse.class);
        } catch (JsonParseException e) {
            throw new SignalCliException("Invalid response from signal-cli daemon", e);
        }
        if (rpcResponse == null) {
            throw new SignalCliException("Empty response from signal-cli daemon", null);
        }
        JsonRpcError error = rpcResponse.error();
        if (error != null) {
            throw new SignalCliException(
                    error.message() + " (code " + error.code() + describeFailures(error.data()) + ")", error.code());
        }
        JsonElement result = rpcResponse.result();
        if (result == null) {
            throw new SignalCliException("Response from signal-cli daemon contains no result", null);
        }
        return result;
    }

    /**
     * A failed {@code send} reports the reason per recipient in {@code error.data.response.results[].type}, e.g.
     * {@code UNREGISTERED_FAILURE} or {@code IDENTITY_FAILURE}.
     *
     * @return the distinct failure types as suffix for an error message, or an empty string if there are none
     */
    private static String describeFailures(@Nullable JsonElement data) {
        try {
            if (data == null || !data.isJsonObject()) {
                return "";
            }
            JsonElement results = data.getAsJsonObject().getAsJsonObject("response").get("results");
            Set<String> types = new TreeSet<>();
            for (JsonElement result : results.getAsJsonArray()) {
                String type = result.getAsJsonObject().get("type").getAsString();
                if (!"SUCCESS".equals(type)) {
                    types.add(type);
                }
            }
            return types.isEmpty() ? "" : ", " + String.join(", ", types);
        } catch (RuntimeException e) {
            // the details are optional and their structure depends on the command
            return "";
        }
    }

    private <T> T parse(JsonElement json, TypeToken<T> type) throws SignalCliException {
        try {
            T value = gson.fromJson(json, type);
            if (value == null) {
                throw new SignalCliException("Empty result from signal-cli daemon", null);
            }
            return value;
        } catch (JsonParseException e) {
            throw new SignalCliException("Invalid result from signal-cli daemon", e);
        }
    }

    /**
     * Translates HTTP status codes of the signal-cli HTTP server into a message helping to fix the setup.
     */
    static String describeHttpError(int status) {
        return switch (status) {
            case HttpStatus.MISDIRECTED_REQUEST_421 ->
                "signal-cli rejected the host name of the URL; use the address the daemon is bound to or bind it to 0.0.0.0";
            case HttpStatus.NOT_FOUND_404 -> "Endpoint not found; is the daemon started with --http?";
            case HttpStatus.BAD_REQUEST_400 -> "Request rejected by signal-cli; check the configured account";
            case HttpStatus.UNAUTHORIZED_401, HttpStatus.FORBIDDEN_403 ->
                "Access denied (HTTP status " + status + "); check the configured user name and password";
            case HttpStatus.MOVED_PERMANENTLY_301, HttpStatus.FOUND_302, HttpStatus.SEE_OTHER_303,
                    HttpStatus.TEMPORARY_REDIRECT_307, HttpStatus.PERMANENT_REDIRECT_308 ->
                "The URL is redirected (HTTP status " + status + "); configure the final URL";
            default -> "Unexpected HTTP status " + status + " from signal-cli daemon";
        };
    }
}
