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

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.eclipse.jetty.client.HttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.openhab.binding.signalcli.internal.api.dto.SignalCliDto.Group;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Tests {@link SignalCliRpcClient} and {@link SignalCliEventStream} against a local HTTP server mimicking the
 * signal-cli daemon.
 *
 * @author Max Mustermann - Initial contribution
 */
@NonNullByDefault
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class SignalCliHttpApiTest {

    private static final long WAIT_SECONDS = 30;

    private final Gson gson = new Gson();
    private final HttpClient httpClient = new HttpClient();
    private final ExecutorService serverExecutor = Executors.newCachedThreadPool();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final CountDownLatch releaseStreams = new CountDownLatch(1);
    private @Nullable HttpServer server;
    private URI baseUri = URI.create("http://localhost/");

    @BeforeEach
    void setUp() throws Exception {
        httpClient.start();
        HttpServer httpServer = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        httpServer.setExecutor(serverExecutor);
        httpServer.start();
        server = httpServer;
        baseUri = URI.create("http://127.0.0.1:" + httpServer.getAddress().getPort() + "/");
    }

    @AfterEach
    void tearDown() throws Exception {
        releaseStreams.countDown();
        HttpServer httpServer = server;
        if (httpServer != null) {
            httpServer.stop(0);
        }
        httpClient.stop();
        scheduler.shutdownNow();
        serverExecutor.shutdownNow();
    }

    private HttpServer server() {
        HttpServer httpServer = server;
        assertNotNull(httpServer);
        return httpServer;
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    // JSON-RPC

    @Test
    void sendMessagePostsJsonRpcRequest() throws Exception {
        BlockingQueue<JsonObject> requests = new LinkedBlockingQueue<>();
        server().createContext("/api/v1/rpc", exchange -> {
            String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
            assertNotNull(contentType);
            assertTrue(contentType.startsWith("application/json"), contentType);
            JsonObject request = JsonParser
                    .parseString(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            requests.add(request);
            respond(exchange, 200, "{\"jsonrpc\":\"2.0\",\"result\":{\"timestamp\":999,\"results\":[]},\"id\":"
                    + request.get("id") + "}");
        });
        SignalCliRpcClient client = new SignalCliRpcClient(httpClient, gson, baseUri, "+4911", null);

        long timestamp = client.sendMessage(new SignalRecipient.Individual("+4922"), "Hallo", List.of());

        assertEquals(999, timestamp);
        JsonObject request = requests.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals("2.0", request.get("jsonrpc").getAsString());
        assertEquals("send", request.get("method").getAsString());
        JsonObject params = request.getAsJsonObject("params");
        assertEquals("Hallo", params.get("message").getAsString());
        assertEquals("+4922", params.getAsJsonArray("recipient").get(0).getAsString());
        assertEquals("+4911", params.get("account").getAsString());
        assertFalse(params.has("attachments"));
    }

    @Test
    void jsonRpcErrorIsReportedWithCode() {
        server().createContext("/api/v1/rpc", exchange -> respond(exchange, 200,
                "{\"jsonrpc\":\"2.0\",\"error\":{\"code\":-4,\"message\":\"Failed to send message due to untrusted identities\",\"data\":null},\"id\":\"1\"}"));
        SignalCliRpcClient client = new SignalCliRpcClient(httpClient, gson, baseUri, null, null);

        SignalCliException e = assertThrows(SignalCliException.class,
                () -> client.sendMessage(new SignalRecipient.NoteToSelf(), "x", List.of()));

        assertEquals(-4, e.getErrorCode());
        assertFalse(e.isCommunicationError());
    }

    @Test
    void rejectedHostHeaderIsCommunicationErrorWithHint() {
        server().createContext("/api/v1/rpc", exchange -> respond(exchange, 421, ""));
        SignalCliRpcClient client = new SignalCliRpcClient(httpClient, gson, baseUri, null, null);

        SignalCliException e = assertThrows(SignalCliException.class, client::listGroups);

        assertTrue(e.isCommunicationError());
        assertTrue(String.valueOf(e.getMessage()).contains("host name"), e.getMessage());
    }

    @Test
    void unreachableDaemonIsCommunicationError() {
        server().stop(0);
        SignalCliRpcClient client = new SignalCliRpcClient(httpClient, gson, baseUri, null, null);

        SignalCliException e = assertThrows(SignalCliException.class, client::listContacts);

        assertTrue(e.isCommunicationError());
    }

    @Test
    void listGroupsParsesResult() throws Exception {
        server().createContext("/api/v1/rpc", exchange -> respond(exchange, 200,
                "{\"jsonrpc\":\"2.0\",\"result\":[{\"id\":\"Pmpi+EfP=\",\"name\":\"My Group\",\"isMember\":true,\"isBlocked\":false,\"members\":[]}],\"id\":\"1\"}"));
        SignalCliRpcClient client = new SignalCliRpcClient(httpClient, gson, baseUri, null, null);

        List<Group> groups = client.listGroups();

        assertEquals(List.of(new Group("Pmpi+EfP=", "My Group", true, false)), groups);
    }

    @Test
    void sendFailureIncludesReasonPerRecipient() {
        server().createContext("/api/v1/rpc", exchange -> respond(exchange, 200,
                "{\"jsonrpc\":\"2.0\",\"error\":{\"code\":-1,\"message\":\"Failed to send message\",\"data\":{\"response\":"
                        + "{\"timestamp\":1,\"results\":[{\"recipientAddress\":{\"number\":\"+4922\"},\"type\":\"UNREGISTERED_FAILURE\"}]}}},\"id\":\"1\"}"));
        SignalCliRpcClient client = new SignalCliRpcClient(httpClient, gson, baseUri, null, null);

        SignalCliException e = assertThrows(SignalCliException.class,
                () -> client.sendMessage(new SignalRecipient.Individual("+4922"), "x", List.of()));

        assertTrue(String.valueOf(e.getMessage()).contains("UNREGISTERED_FAILURE"), e.getMessage());
    }

    @Test
    void sendsAuthorizationHeader() throws Exception {
        BlockingQueue<String> headers = new LinkedBlockingQueue<>();
        server().createContext("/api/v1/rpc", exchange -> {
            headers.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            respond(exchange, 200, "{\"jsonrpc\":\"2.0\",\"result\":[],\"id\":\"1\"}");
        });
        SignalCliRpcClient client = new SignalCliRpcClient(httpClient, gson, baseUri, null, "Basic dTpw");

        client.listContacts();

        assertEquals("Basic dTpw", headers.poll(WAIT_SECONDS, TimeUnit.SECONDS));
    }

    @Test
    void doesNotFollowRedirects() {
        BlockingQueue<String> redirectedRequests = new LinkedBlockingQueue<>();
        server().createContext("/api/v1/rpc", exchange -> {
            exchange.getResponseHeaders().add("Location", baseUri.resolve("elsewhere").toString());
            respond(exchange, 307, "");
        });
        server().createContext("/elsewhere", exchange -> {
            redirectedRequests.add("redirected");
            respond(exchange, 200, "{\"jsonrpc\":\"2.0\",\"result\":[],\"id\":\"1\"}");
        });
        SignalCliRpcClient client = new SignalCliRpcClient(httpClient, gson, baseUri, null, "Basic dTpw");

        SignalCliException e = assertThrows(SignalCliException.class, client::listContacts);

        assertTrue(String.valueOf(e.getMessage()).contains("redirected"), e.getMessage());
        assertTrue(redirectedRequests.isEmpty());
    }

    @Test
    void acceptsLargeResponses() throws Exception {
        // larger than the 2 MiB a Jetty ContentResponse buffers by default
        String members = "\"x\",".repeat(600_000) + "\"x\"";
        server().createContext("/api/v1/rpc", exchange -> respond(exchange, 200,
                "{\"jsonrpc\":\"2.0\",\"result\":[{\"id\":\"a=\",\"name\":\"Big\",\"isMember\":true,\"isBlocked\":false,\"members\":["
                        + members + "]}],\"id\":\"1\"}"));
        SignalCliRpcClient client = new SignalCliRpcClient(httpClient, gson, baseUri, null, null);

        assertEquals(List.of(new Group("a=", "Big", true, false)), client.listGroups());
    }

    @Test
    void keepsPathPrefixOfBaseUri() throws Exception {
        server().createContext("/signal/api/v1/rpc",
                exchange -> respond(exchange, 200, "{\"jsonrpc\":\"2.0\",\"result\":[],\"id\":\"1\"}"));
        SignalCliRpcClient client = new SignalCliRpcClient(httpClient, gson, baseUri.resolve("signal/"), null, null);

        assertEquals(List.of(), client.listContacts());
    }

    // Server-Sent Events

    private static class RecordingListener implements SignalCliEventStream.Listener {
        final BlockingQueue<String> calls = new LinkedBlockingQueue<>();

        @Override
        public void onConnected() {
            calls.add("connected");
        }

        @Override
        public void onEvent(String type, String data) {
            calls.add(type + ":" + data);
        }

        @Override
        public void onDisconnected(String reason, boolean configurationProblem) {
            calls.add("disconnected:" + configurationProblem);
        }

        String next() throws InterruptedException {
            String call = calls.poll(WAIT_SECONDS, TimeUnit.SECONDS);
            assertNotNull(call, "Expected callback was not invoked");
            return call;
        }
    }

    private static void startEventStream(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        exchange.getResponseBody().flush();
    }

    private static void writeEvent(HttpExchange exchange, String text) throws IOException {
        exchange.getResponseBody().write(text.getBytes(StandardCharsets.UTF_8));
        exchange.getResponseBody().flush();
    }

    @Test
    void receivesEventsAndReconnectsWithLastEventId() throws Exception {
        BlockingQueue<Map<String, @Nullable String>> requests = new LinkedBlockingQueue<>();
        server().createContext("/api/v1/events", exchange -> {
            String lastEventId = exchange.getRequestHeaders().getFirst("Last-Event-ID");
            requests.add(Map.of("query", String.valueOf(exchange.getRequestURI().getRawQuery()), "lastEventId",
                    String.valueOf(lastEventId)));
            startEventStream(exchange);
            if (lastEventId == null) {
                writeEvent(exchange, ":\nid:run-1\nevent:receive\ndata:{\"n\":1}\n\n");
                exchange.close(); // simulates a lost connection
            } else {
                writeEvent(exchange, "id:run-2\nevent:receive\ndata:{\"n\":2}\n\n");
                try {
                    releaseStreams.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                exchange.close();
            }
        });
        RecordingListener listener = new RecordingListener();
        SignalCliEventStream stream = new SignalCliEventStream(httpClient, baseUri, "+4911", null, scheduler, listener);

        stream.start();
        try {
            assertEquals("connected", listener.next());
            assertEquals("receive:{\"n\":1}", listener.next());
            assertEquals("disconnected:false", listener.next());
            assertEquals("connected", listener.next());
            assertEquals("receive:{\"n\":2}", listener.next());
        } finally {
            stream.stop();
        }

        Map<String, @Nullable String> first = requests.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        Map<String, @Nullable String> second = requests.poll(WAIT_SECONDS, TimeUnit.SECONDS);
        assertNotNull(first);
        assertNotNull(second);
        assertEquals("account=%2B4911", first.get("query"));
        assertEquals("null", first.get("lastEventId"));
        assertEquals("run-1", second.get("lastEventId"));
    }

    @Test
    void rejectedRequestIsReportedAsConfigurationProblem() throws Exception {
        server().createContext("/api/v1/events", exchange -> respond(exchange, 400, ""));
        RecordingListener listener = new RecordingListener();
        SignalCliEventStream stream = new SignalCliEventStream(httpClient, baseUri, "+4999", null, scheduler, listener);

        stream.start();
        try {
            assertEquals("disconnected:true", listener.next());
        } finally {
            stream.stop();
        }
    }

    @Test
    void responseOfOtherContentTypeIsReportedAsConfigurationProblem() throws Exception {
        server().createContext("/api/v1/events", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, 0);
            writeEvent(exchange, "<html>Please log in</html>");
            exchange.close();
        });
        RecordingListener listener = new RecordingListener();
        SignalCliEventStream stream = new SignalCliEventStream(httpClient, baseUri, null, null, scheduler, listener);

        stream.start();
        try {
            assertEquals("disconnected:true", listener.next());
        } finally {
            stream.stop();
        }
    }

    @Test
    void stopClosesStreamWithoutCallbacks() throws Exception {
        CountDownLatch requestReceived = new CountDownLatch(1);
        server().createContext("/api/v1/events", exchange -> {
            startEventStream(exchange);
            requestReceived.countDown();
            try {
                releaseStreams.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        RecordingListener listener = new RecordingListener();
        SignalCliEventStream stream = new SignalCliEventStream(httpClient, baseUri, null, null, scheduler, listener);

        stream.start();
        assertTrue(requestReceived.await(WAIT_SECONDS, TimeUnit.SECONDS));
        assertEquals("connected", listener.next());
        stream.stop();

        // a disconnect callback would be delivered right after the abort; give it a bounded chance to show up
        assertNull(listener.calls.poll(2, TimeUnit.SECONDS));
    }
}
