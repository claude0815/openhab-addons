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

import static org.junit.jupiter.api.Assertions.*;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.HttpClient;
import org.eclipse.jetty.websocket.client.WebSocketClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Contact;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Group;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Tests the REST API client and receiver against a local HTTP server simulating signal-cli-rest-api.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
class RestApiTest {

    private static final long WAIT_SECONDS = 30;
    private static final String ACCOUNT = "+4911";
    private static final String MESSAGE = "{\"envelope\":{\"sourceNumber\":\"+4922\",\"timestamp\":1,"
            + "\"dataMessage\":{\"timestamp\":1,\"message\":\"Hi\"}},\"account\":\"+4911\"}";

    private final Gson gson = new Gson();
    private final HttpClient httpClient = new HttpClient();
    private final WebSocketClient webSocketClient = new WebSocketClient(httpClient);
    private final ExecutorService serverExecutor = Executors.newCachedThreadPool();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private @Nullable HttpServer server;
    private @Nullable ServerSocket rawServer;
    private URI baseUri = URI.create("http://localhost/");

    @BeforeEach
    void setUp() throws Exception {
        httpClient.start();
        webSocketClient.start();
        HttpServer httpServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        httpServer.setExecutor(serverExecutor);
        httpServer.start();
        server = httpServer;
        baseUri = URI.create("http://127.0.0.1:" + httpServer.getAddress().getPort() + "/");
    }

    @AfterEach
    void tearDown() throws Exception {
        HttpServer httpServer = server;
        if (httpServer != null) {
            httpServer.stop(0);
        }
        ServerSocket localRawServer = rawServer;
        if (localRawServer != null) {
            localRawServer.close();
        }
        webSocketClient.stop();
        httpClient.stop();
        scheduler.shutdownNow();
        serverExecutor.shutdownNow();
    }

    private HttpServer server() {
        HttpServer httpServer = server;
        assertNotNull(httpServer);
        return httpServer;
    }

    private RestApiClient client(@Nullable String authorization) {
        return new RestApiClient(httpClient, gson, baseUri, ACCOUNT, authorization);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String body(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    // sending

    @Test
    void sendMessagePostsV2SendRequest() throws Exception {
        BlockingQueue<Map<String, String>> requests = new LinkedBlockingQueue<>();
        server().createContext("/v2/send", exchange -> {
            requests.add(Map.of("method", exchange.getRequestMethod(), "body", body(exchange), "authorization",
                    String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"))));
            respond(exchange, 201, "[{\"timestamp\":\"1700000000000\"}]");
        });

        long timestamp = client("Basic dTpw").sendMessage(new SignalRecipient.Individual("+49 170 1234-5678"), "Hi",
                List.of("data:image/png;base64,AAAA"));

        assertEquals(1700000000000L, timestamp);
        Map<String, String> request = requests.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals("POST", request.get("method"));
        assertEquals("Basic dTpw", request.get("authorization"));
        JsonObject body = JsonParser.parseString(String.valueOf(request.get("body"))).getAsJsonObject();
        assertEquals(ACCOUNT, body.get("number").getAsString());
        assertEquals("+4917012345678", body.getAsJsonArray("recipients").get(0).getAsString());
        assertEquals("Hi", body.get("message").getAsString());
        assertEquals("data:image/png;base64,AAAA", body.getAsJsonArray("base64_attachments").get(0).getAsString());
    }

    @Test
    void recipientsAreTranslatedToRestApiFormat() {
        RestApiClient client = client(null);
        String groupId = "Pmpi+EfPWmsxiomLe9Nx2XF9HOE483p6iKiFj65iMwI=";
        String restGroupId = "group." + Base64.getEncoder().encodeToString(groupId.getBytes(StandardCharsets.UTF_8));

        assertEquals(restGroupId, client.toRestRecipient(new SignalRecipient.Group(groupId)));
        assertEquals(restGroupId, client.toRestRecipient(new SignalRecipient.Group(restGroupId)));
        assertEquals(groupId, RestApiClient.toSignalCliGroupId(restGroupId));
        assertEquals(groupId, RestApiClient.toSignalCliGroupId(groupId));
        assertEquals(ACCOUNT, client.toRestRecipient(new SignalRecipient.NoteToSelf()));
        String aci = "11111111-1111-4111-8111-111111111111";
        assertEquals(aci, client.toRestRecipient(new SignalRecipient.Individual("u:" + aci)));
        assertEquals("alice.42", client.toRestRecipient(new SignalRecipient.Individual("alice.42")));
    }

    @Test
    void acceptsSingleObjectAsSendResponse() throws Exception {
        server().createContext("/v2/send", exchange -> respond(exchange, 201, "{\"timestamp\":\"5\"}"));

        assertEquals(5, client(null).sendMessage(new SignalRecipient.Individual("+4922"), "Hi", List.of()));
    }

    @Test
    void sendFailureOfRecipientIsReported() {
        server().createContext("/v2/send", exchange -> respond(exchange, 201,
                "[{\"timestamp\":\"5\",\"errors\":{\"recipients\":[{\"number\":\"+4922\",\"reason\":\"UNREGISTERED_FAILURE\"}]}}]"));

        SignalCliException e = assertThrows(SignalCliException.class,
                () -> client(null).sendMessage(new SignalRecipient.Individual("+4922"), "Hi", List.of()));
        assertTrue(String.valueOf(e.getMessage()).contains("UNREGISTERED_FAILURE"), e.getMessage());
        assertFalse(e.isCommunicationError());
    }

    @Test
    void rejectedRequestIncludesErrorOfServer() {
        server().createContext("/v2/send",
                exchange -> respond(exchange, 400, "{\"error\":\"Invalid account identifier\"}"));

        SignalCliException e = assertThrows(SignalCliException.class,
                () -> client(null).sendMessage(new SignalRecipient.Individual("+4922"), "Hi", List.of()));
        assertTrue(String.valueOf(e.getMessage()).contains("Invalid account identifier"), e.getMessage());
    }

    // contacts and groups

    @Test
    void listContactsMapsFields() throws Exception {
        BlockingQueue<String> paths = new LinkedBlockingQueue<>();
        server().createContext("/v1/contacts", exchange -> {
            paths.add(exchange.getRequestURI().getRawPath());
            respond(exchange, 200, """
                    [{"number":"+4922","uuid":"u-1","name":"","profile_name":"Alice P","username":"alice.42",
                      "blocked":false,"profile":{"given_name":"Alice","lastname":"P"}},
                     {"number":"+4933","uuid":"u-2","name":"Bob","blocked":true}]
                    """);
        });

        List<Contact> contacts = client(null).listContacts();

        assertEquals("/v1/contacts/%2B4911", paths.poll(WAIT_SECONDS, TimeUnit.SECONDS));
        assertEquals(2, contacts.size());
        Contact alice = contacts.get(0);
        assertEquals("+4922", alice.number());
        assertEquals("u-1", alice.uuid());
        assertEquals("alice.42", alice.username());
        assertEquals("Alice P", alice.name());
        assertNotNull(alice.profile());
        assertEquals("Alice", alice.profile().givenName());
        assertFalse(alice.isBlocked());
        assertEquals("Bob", contacts.get(1).name());
        assertTrue(contacts.get(1).isBlocked());
    }

    @Test
    void listGroupsUsesGroupIdOfSignalCli() throws Exception {
        String groupId = "Pmpi+EfPWmsxiomLe9Nx2XF9HOE483p6iKiFj65iMwI=";
        String restGroupId = "group." + Base64.getEncoder().encodeToString(groupId.getBytes(StandardCharsets.UTF_8));
        server().createContext("/v1/groups",
                exchange -> respond(exchange, 200,
                        "[{\"id\":\"" + restGroupId + "\",\"internal_id\":\"" + groupId
                                + "\",\"name\":\"Family\",\"member\":true,\"blocked\":false}," + "{\"id\":\""
                                + restGroupId + "\",\"name\":\"Old\",\"member\":false,\"blocked\":false}]"));

        List<Group> groups = client(null).listGroups();

        assertEquals(2, groups.size());
        assertEquals(groupId, groups.get(0).id());
        assertEquals("Family", groups.get(0).name());
        assertTrue(groups.get(0).isMember());
        assertEquals(groupId, groups.get(1).id());
        assertFalse(groups.get(1).isMember());
    }

    // receiving by polling

    @Test
    void receiverPollsMessagesIfNotInJsonRpcMode() throws Exception {
        BlockingQueue<String> queries = new LinkedBlockingQueue<>();
        server().createContext("/v1/about", exchange -> respond(exchange, 200, "{\"mode\":\"normal\"}"));
        List<String> responses = new ArrayList<>(List.of("[" + MESSAGE + "]"));
        server().createContext("/v1/receive", exchange -> {
            queries.add(exchange.getRequestURI().getRawPath() + "?" + exchange.getRequestURI().getRawQuery());
            synchronized (responses) {
                respond(exchange, 200, responses.isEmpty() ? "[]" : responses.remove(0));
            }
        });
        RecordingListener listener = new RecordingListener(WAIT_SECONDS);
        RestApiReceiver receiver = new RestApiReceiver(client(null), webSocketClient, scheduler, Duration.ofMillis(100),
                listener);

        receiver.start();
        try {
            assertEquals("connected", listener.next());
            assertEquals(Map.of("server", "signal-cli-rest-api", "serverMode", "normal", "receiveMethod",
                    "Polling every 0 s"), listener.properties);
            assertEquals("receive:" + JsonParser.parseString(MESSAGE), listener.next());
            String first = queries.poll(WAIT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(first);
            assertTrue(first.startsWith("/v1/receive/%2B4911?"), first);
            assertTrue(first.contains("ignore_attachments=true"), first);
            // polling continues
            assertNotNull(queries.poll(WAIT_SECONDS, TimeUnit.SECONDS));
        } finally {
            receiver.stop();
        }
    }

    @Test
    void urlWithoutRestApiIsConfigurationProblem() throws Exception {
        server().createContext("/v1/about", exchange -> respond(exchange, 404, "404 page not found"));
        RecordingListener listener = new RecordingListener(WAIT_SECONDS);
        RestApiReceiver receiver = new RestApiReceiver(client(null), webSocketClient, scheduler, Duration.ofMillis(100),
                listener);

        receiver.start();
        try {
            assertEquals("disconnected:true", listener.next());
        } finally {
            receiver.stop();
        }
    }

    @Test
    void failedPollIsCommunicationError() throws Exception {
        server().createContext("/v1/about", exchange -> respond(exchange, 200, "{\"mode\":\"native\"}"));
        server().createContext("/v1/receive", exchange -> respond(exchange, 500, ""));
        RecordingListener listener = new RecordingListener(WAIT_SECONDS);
        RestApiReceiver receiver = new RestApiReceiver(client(null), webSocketClient, scheduler, Duration.ofMillis(100),
                listener);

        receiver.start();
        try {
            assertEquals("disconnected:false", listener.next());
        } finally {
            receiver.stop();
        }
    }

    // receiving via WebSocket

    /**
     * Minimal server for the WebSocket test: answers {@code /v1/about} and accepts the WebSocket upgrade of
     * {@code /v1/receive/...}, then sends the given text frames and closes the connection.
     */
    private BlockingQueue<Map<String, String>> startWebSocketServer(List<String> frames) throws IOException {
        ServerSocket serverSocket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        rawServer = serverSocket;
        baseUri = URI.create("http://127.0.0.1:" + serverSocket.getLocalPort() + "/");
        BlockingQueue<Map<String, String>> upgrades = new LinkedBlockingQueue<>();
        serverExecutor.execute(() -> {
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    serverExecutor.execute(() -> handleRawConnection(socket, frames, upgrades));
                } catch (IOException e) {
                    return;
                }
            }
        });
        return upgrades;
    }

    private static void handleRawConnection(Socket socket, List<String> frames,
            BlockingQueue<Map<String, String>> upgrades) {
        try (socket) {
            InputStream in = socket.getInputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.ISO_8859_1));
            String requestLine = reader.readLine();
            Map<String, String> headers = new HashMap<>();
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT), line.substring(colon + 1).trim());
            }
            OutputStream out = socket.getOutputStream();
            if (requestLine.startsWith("GET /v1/about ")) {
                byte[] body = "{\"mode\":\"json-rpc\"}".getBytes(StandardCharsets.UTF_8);
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + body.length
                        + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
                out.write(body);
                out.flush();
                return;
            }
            upgrades.add(Map.of("path", requestLine.split(" ")[1], "authorization",
                    String.valueOf(headers.get("authorization"))));
            String accept = Base64.getEncoder()
                    .encodeToString(MessageDigest.getInstance("SHA-1")
                            .digest((headers.get("sec-websocket-key") + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")
                                    .getBytes(StandardCharsets.ISO_8859_1)));
            out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            for (String frame : frames) {
                byte[] payload = frame.getBytes(StandardCharsets.UTF_8);
                out.write(0x81);
                if (payload.length < 126) {
                    out.write(payload.length);
                } else {
                    out.write(126);
                    out.write(payload.length >> 8);
                    out.write(payload.length & 0xFF);
                }
                out.write(payload);
            }
            out.flush();
            // keeps the connection open until the client closes it or the test ends
            in.transferTo(OutputStream.nullOutputStream());
        } catch (Exception e) {
            // connection closed
        }
    }

    @Test
    void receiverUsesWebSocketInJsonRpcMode() throws Exception {
        BlockingQueue<Map<String, String>> upgrades = startWebSocketServer(
                List.of("{\"error\":\"could not decrypt\"}", MESSAGE));
        RecordingListener listener = new RecordingListener(WAIT_SECONDS);
        RestApiReceiver receiver = new RestApiReceiver(client("Basic dTpw"), webSocketClient, scheduler,
                Duration.ofSeconds(30), listener);

        receiver.start();
        try {
            assertEquals("connected", listener.next());
            assertEquals("json-rpc", listener.properties.get("serverMode"));
            assertEquals("WebSocket", listener.properties.get("receiveMethod"));
            // the error message is not passed on
            assertEquals("receive:" + MESSAGE, listener.next());
        } finally {
            receiver.stop();
        }
        Map<String, String> upgrade = upgrades.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        assertNotNull(upgrade);
        assertEquals("/v1/receive/%2B4911", upgrade.get("path"));
        assertEquals("Basic dTpw", upgrade.get("authorization"));
        assertNull(listener.poll(1));
    }

    @Test
    void receiveWebSocketUriKeepsPathPrefixAndScheme() {
        baseUri = URI.create("https://host/signal/");
        assertEquals(URI.create("wss://host/signal/v1/receive/%2B4911"), client(null).receiveWebSocketUri());
        baseUri = URI.create("http://host:8080/");
        assertEquals(URI.create("ws://host:8080/v1/receive/%2B4911"), client(null).receiveWebSocketUri());
    }
}
