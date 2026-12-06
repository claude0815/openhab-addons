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
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.BufferingResponseListener;
import org.eclipse.jetty.client.CompletableResponseListener;
import org.eclipse.jetty.client.ContentResponse;
import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.client.Result;
import org.eclipse.jetty.client.StringRequestContent;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.http.HttpMethod;
import org.eclipse.jetty.http.HttpStatus;
import org.openhab.binding.signalcli.internal.api.dto.RestApiDto;
import org.openhab.binding.signalcli.internal.api.dto.RestApiDto.About;
import org.openhab.binding.signalcli.internal.api.dto.RestApiDto.SendError;
import org.openhab.binding.signalcli.internal.api.dto.RestApiDto.SendRequest;
import org.openhab.binding.signalcli.internal.api.dto.RestApiDto.SendResponse;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Contact;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Group;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Profile;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

/**
 * Client for the REST API of the signal-cli-rest-api container
 * (<a href="https://github.com/bbernhard/signal-cli-rest-api">bbernhard/signal-cli-rest-api</a>).
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
public class RestApiClient implements SignalApi {

    /** Prefix of group ids of the REST API, which are the base64 encoded group ids of signal-cli. */
    public static final String GROUP_PREFIX = "group.";

    private static final long REQUEST_TIMEOUT_SECONDS = 60;
    /** The list of groups contains all members of all groups, so it can exceed Jetty's default limit of 2 MiB. */
    private static final int MAX_RESPONSE_SIZE = 16 * 1024 * 1024;
    private static final Pattern PHONE_NUMBER = Pattern.compile("\\+\\d+");
    private static final Pattern PHONE_NUMBER_SEPARATORS = Pattern.compile("[\\s()/.-]");

    private final HttpClient httpClient;
    private final Gson gson;
    private final URI baseUri;
    private final String account;
    private final @Nullable String authorization;

    /**
     * @param baseUri base URI of the REST API ending with a slash, e.g. {@code http://localhost:8080/}
     * @param account phone number of the account
     * @param authorization value of the {@code Authorization} header, or {@code null} to send none
     */
    public RestApiClient(HttpClient httpClient, Gson gson, URI baseUri, String account,
            @Nullable String authorization) {
        this.httpClient = httpClient;
        this.gson = gson;
        this.baseUri = baseUri;
        this.account = account;
        this.authorization = authorization;
    }

    @Override
    public long sendMessage(SignalRecipient recipient, String message, List<String> attachments)
            throws SignalCliException, InterruptedException {
        SendRequest body = new SendRequest(account, List.of(toRestRecipient(recipient)), message, attachments);
        JsonElement result = call(HttpMethod.POST, "v2/send", gson.toJson(body));
        // older versions of the REST API return a single object, newer ones an array with one entry per request
        List<SendResponse> responses = new ArrayList<>();
        try {
            for (JsonElement entry : result.isJsonArray() ? result.getAsJsonArray() : List.of(result)) {
                SendResponse response = gson.fromJson(entry, SendResponse.class);
                if (response != null) {
                    responses.add(response);
                }
            }
        } catch (JsonParseException e) {
            // the message was accepted, only the timestamp is unknown
            return 0;
        }
        Set<String> failures = new TreeSet<>();
        long timestamp = 0;
        for (SendResponse response : responses) {
            RestApiDto.SendErrors errors = response.errors();
            List<SendError> recipients = errors == null ? null : errors.recipients();
            if (recipients != null) {
                for (SendError error : recipients) {
                    failures.add(Objects.requireNonNullElse(error.reason(), "UNKNOWN"));
                }
            }
            timestamp = parseTimestamp(response.timestamp());
        }
        if (!failures.isEmpty()) {
            throw new SignalCliException("Message could not be delivered (" + String.join(", ", failures) + ")",
                    HttpStatus.CREATED_201);
        }
        return timestamp;
    }

    private static long parseTimestamp(@Nullable String timestamp) {
        try {
            return timestamp == null ? 0 : Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @Override
    public List<Contact> listContacts() throws SignalCliException, InterruptedException {
        List<RestApiDto.Contact> contacts = parse(call(HttpMethod.GET, "v1/contacts/" + encodedAccount(), null),
                new TypeToken<List<RestApiDto.Contact>>() {
                });
        List<Contact> result = new ArrayList<>(contacts.size());
        for (RestApiDto.Contact contact : contacts) {
            RestApiDto.ContactProfile profile = contact.profile();
            String name = contact.name();
            result.add(new Contact(contact.number(), contact.uuid(), contact.username(),
                    name == null || name.isBlank() ? contact.profileName() : name,
                    profile == null ? null : new Profile(profile.givenName(), profile.familyName()), contact.blocked(),
                    false));
        }
        return result;
    }

    @Override
    public List<Group> listGroups() throws SignalCliException, InterruptedException {
        List<RestApiDto.Group> groups = parse(call(HttpMethod.GET, "v1/groups/" + encodedAccount(), null),
                new TypeToken<List<RestApiDto.Group>>() {
                });
        List<Group> result = new ArrayList<>(groups.size());
        for (RestApiDto.Group group : groups) {
            String id = group.internalId();
            if (id == null || id.isBlank()) {
                id = toSignalCliGroupId(group.id());
            }
            result.add(new Group(id, group.name(), group.member(), group.blocked()));
        }
        return result;
    }

    /**
     * Requests {@code GET /v1/about} asynchronously.
     *
     * @param onFailure called with a message helping to fix the setup and whether it is most likely a
     *            configuration problem
     */
    public void about(Consumer<About> onSuccess, FailureHandler onFailure) {
        callAsync(HttpMethod.GET, "v1/about", json -> {
            try {
                About about = gson.fromJson(json, About.class);
                if (about == null || about.mode() == null) {
                    onFailure.onFailure("The URL does not provide the REST API of signal-cli-rest-api", true);
                } else {
                    onSuccess.accept(about);
                }
            } catch (JsonParseException e) {
                onFailure.onFailure("The URL does not provide the REST API of signal-cli-rest-api", true);
            }
        }, onFailure);
    }

    /**
     * Fetches received messages asynchronously with {@code GET /v1/receive/{number}}, which is only supported if
     * the container does not run in {@code json-rpc} mode. The messages are removed from the server.
     *
     * @param onSuccess called with the received messages in the format of signal-cli
     */
    public @Nullable Request receive(Consumer<List<String>> onSuccess, FailureHandler onFailure) {
        String path = "v1/receive/" + encodedAccount()
                + "?timeout=1&ignore_attachments=true&ignore_stories=true&ignore_avatars=true&ignore_stickers=true";
        return callAsync(HttpMethod.GET, path, json -> {
            List<String> events = new ArrayList<>();
            try {
                JsonElement element = JsonParser.parseString(json);
                if (element.isJsonArray()) {
                    JsonArray array = element.getAsJsonArray();
                    for (JsonElement event : array) {
                        if (event.isJsonObject()) {
                            events.add(event.toString());
                        }
                    }
                }
            } catch (JsonParseException e) {
                onFailure.onFailure("Invalid response of signal-cli-rest-api: " + e.getMessage(), false);
                return;
            }
            onSuccess.accept(events);
        }, onFailure);
    }

    /**
     * @return the URI of the WebSocket delivering received messages in {@code json-rpc} mode
     */
    public URI receiveWebSocketUri() {
        URI uri = baseUri.resolve("v1/receive/" + encodedAccount());
        String scheme = "https".equalsIgnoreCase(uri.getScheme()) ? "wss" : "ws";
        return URI.create(scheme + uri.toString().substring(uri.getScheme().length()));
    }

    public @Nullable String getAuthorization() {
        return authorization;
    }

    private String encodedAccount() {
        return URLEncoder.encode(account, StandardCharsets.UTF_8);
    }

    /**
     * The REST API distinguishes recipients by their format only: {@code +} followed by digits is a phone number,
     * {@code group.} a group, a UUID an ACI and everything else a username.
     */
    String toRestRecipient(SignalRecipient recipient) {
        return switch (recipient) {
            case SignalRecipient.Individual individual -> toRestIndividual(individual.identifier());
            case SignalRecipient.Group group -> toRestGroupId(group.groupId());
            case SignalRecipient.NoteToSelf() -> account;
        };
    }

    private static String toRestIndividual(String identifier) {
        String trimmed = identifier.trim();
        if (trimmed.startsWith("u:")) {
            return trimmed.substring(2);
        }
        String number = PHONE_NUMBER_SEPARATORS.matcher(trimmed).replaceAll("");
        return PHONE_NUMBER.matcher(number).matches() ? number : trimmed;
    }

    static String toRestGroupId(String groupId) {
        return groupId.startsWith(GROUP_PREFIX) ? groupId
                : GROUP_PREFIX + Base64.getEncoder().encodeToString(groupId.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @return the group id of signal-cli for a group id of the REST API ({@code group.} followed by the base64
     *         encoded group id of signal-cli); other values are returned unchanged
     */
    public static String toSignalCliGroupId(String groupId) {
        if (!groupId.startsWith(GROUP_PREFIX)) {
            return groupId;
        }
        try {
            return new String(Base64.getDecoder().decode(groupId.substring(GROUP_PREFIX.length())),
                    StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return groupId;
        }
    }

    private Request newRequest(HttpMethod method, String path, @Nullable String body) {
        // redirects are not followed, so the request body and credentials are only sent to the configured host
        Request request = httpClient.newRequest(baseUri.resolve(path)).method(method).followRedirects(false)
                .headers(h -> h.put(HttpHeader.ACCEPT, "application/json"))
                .timeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (body != null) {
            request.body(new StringRequestContent("application/json", body, StandardCharsets.UTF_8));
        }
        String localAuthorization = authorization;
        if (localAuthorization != null) {
            request.headers(h -> h.put(HttpHeader.AUTHORIZATION, localAuthorization));
        }
        return request;
    }

    private JsonElement call(HttpMethod method, String path, @Nullable String body)
            throws SignalCliException, InterruptedException {
        Request request = newRequest(method, path, body);
        CompletableFuture<ContentResponse> future = new CompletableResponseListener(request, MAX_RESPONSE_SIZE).send();
        ContentResponse response;
        try {
            response = future.get(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            request.abort(e);
            throw e;
        } catch (TimeoutException e) {
            request.abort(e);
            throw new SignalCliException("Timeout waiting for signal-cli-rest-api", e);
        } catch (ExecutionException e) {
            Throwable cause = Objects.requireNonNullElse(e.getCause(), e);
            throw new SignalCliException("signal-cli-rest-api not reachable: " + cause.getMessage(), cause);
        }
        int status = response.getStatus();
        String content = response.getContentAsString();
        if (!HttpStatus.isSuccess(status)) {
            throw new SignalCliException(describeHttpError(status, content), status);
        }
        try {
            JsonElement result = JsonParser.parseString(content);
            if (result.isJsonNull()) {
                throw new SignalCliException("Empty response from signal-cli-rest-api", null);
            }
            return result;
        } catch (JsonParseException e) {
            throw new SignalCliException("Invalid response from signal-cli-rest-api", e);
        }
    }

    private @Nullable Request callAsync(HttpMethod method, String path, Consumer<String> onSuccess,
            FailureHandler onFailure) {
        Request request = newRequest(method, path, null);
        request.send(new BufferingResponseListener(MAX_RESPONSE_SIZE) {
            @Override
            public void onComplete(@Nullable Result result) {
                if (result == null) {
                    return;
                }
                int status = result.getResponse().getStatus();
                Throwable failure = result.getFailure();
                if (failure != null) {
                    onFailure.onFailure("signal-cli-rest-api not reachable: " + failure.getMessage(), false);
                } else if (!HttpStatus.isSuccess(status)) {
                    onFailure.onFailure(describeHttpError(status, getContentAsString()),
                            status != HttpStatus.TOO_MANY_REQUESTS_429 && status >= 300 && status < 500);
                } else {
                    onSuccess.accept(Objects.requireNonNullElse(getContentAsString(), ""));
                }
            }
        });
        return request;
    }

    private <T> T parse(JsonElement json, TypeToken<T> type) throws SignalCliException {
        try {
            T value = gson.fromJson(json, type);
            if (value == null) {
                throw new SignalCliException("Empty result from signal-cli-rest-api", null);
            }
            return value;
        } catch (JsonParseException e) {
            throw new SignalCliException("Invalid result from signal-cli-rest-api", e);
        }
    }

    /**
     * Translates HTTP status codes of the REST API into a message helping to fix the setup; the REST API describes
     * rejected requests in the field {@code error} of the response.
     */
    String describeHttpError(int status, @Nullable String content) {
        String error = null;
        try {
            RestApiDto.Error body = content == null ? null : gson.fromJson(content, RestApiDto.Error.class);
            error = body == null ? null : body.error();
        } catch (JsonParseException e) {
            // e.g. an HTML error page of a reverse proxy
        }
        return switch (status) {
            case HttpStatus.NOT_FOUND_404 ->
                "Endpoint not found; is the URL that of a signal-cli-rest-api container and the account correct?";
            case HttpStatus.BAD_REQUEST_400 ->
                "Request rejected by signal-cli-rest-api" + (error == null ? "" : ": " + error);
            case HttpStatus.TOO_MANY_REQUESTS_429 -> "Rate limited by Signal" + (error == null ? "" : ": " + error);
            default -> error == null ? SignalCliRpcClient.describeHttpError(status)
                    : "signal-cli-rest-api responded with HTTP status " + status + ": " + error;
        };
    }

    /**
     * Callback for a failed asynchronous request.
     */
    @FunctionalInterface
    public interface FailureHandler {
        /**
         * @param configurationProblem {@code true} if the request was rejected in a way that most likely needs a
         *            change of the configuration
         */
        void onFailure(String reason, boolean configurationProblem);
    }
}
