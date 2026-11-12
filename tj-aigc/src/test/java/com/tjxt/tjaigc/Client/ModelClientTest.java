package com.tjxt.tjaigc.Client;

import static org.junit.jupiter.api.Assertions.*;

import com.alibaba.fastjson2.JSON;
import com.sun.net.httpserver.HttpServer;
import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjaigc.Support.VectorSimilarity;
import com.tjxt.tjaigc.Support.AiUsage;

import org.junit.jupiter.api.*;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

class ModelClientTest {
    HttpServer server;
    AiProperties properties;
    ModelClient client;

    @BeforeEach
    void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        properties = new AiProperties();
        properties.setApiKey("test-key");
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        client = new ModelClient(properties, org.mockito.Mockito.mock(AiUsage.class));
    }

    @AfterEach
    void close() {
        server.stop(0);
    }

    @Test
    void streamsChineseChunksAndIgnoresUsageFrames() throws Exception {
        server.createContext(
                "/chat/completions",
                exchange -> {
                    assertEquals(
                            "Bearer test-key",
                            exchange.getRequestHeaders().getFirst("Authorization"));
                    assertTrue(
                            JSON.parseObject(
                                            new String(
                                                    exchange.getRequestBody().readAllBytes(),
                                                    StandardCharsets.UTF_8))
                                    .getBooleanValue("stream"));
                    byte[] bytes =
                            ("data: {\"choices\":[{\"delta\":{\"content\":\"你好\"}}]}\n\n"
                                            + "data: {\"choices\":[]}\n\n"
                                            + "data: [DONE]\n\n")
                                    .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
                    exchange.sendResponseHeaders(200, 0);
                    for (byte b : bytes) exchange.getResponseBody().write(b);
                    exchange.close();
                });
        server.start();
        StringBuilder text = new StringBuilder();
        client.stream(List.of(Map.of("role", "user", "content", "你好")), text::append);
        assertEquals("你好", text.toString());
    }

    @Test
    void rejectsUpstreamFailureWithoutExposingResponseBody() {
        server.createContext(
                "/embeddings",
                exchange -> {
                    exchange.sendResponseHeaders(401, 0);
                    exchange.getResponseBody().write("secret diagnostic".getBytes());
                    exchange.close();
                });
        server.start();
        Exception error = assertThrows(Exception.class, () -> client.embed("资料"));
        assertFalse(error.getMessage().contains("secret"));
    }

    @Test
    void rejectsMissingKeyBeforeNetworkRequest() {
        properties.setApiKey("");
        assertThrows(
                com.tjxt.tjcommon.Exceptions.BadRequestException.class, client::requireConfigured);
    }

    @Test
    void retriesTransientFailureBeforeUsingTheConfiguredFallback() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/chat/completions", exchange -> {
            calls.incrementAndGet();
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.createContext("/fallback/chat/completions", exchange -> {
            var body = JSON.parseObject(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] result = JSON.toJSONBytes(Map.of("model", body.getString("model")));
            exchange.sendResponseHeaders(200, result.length);
            exchange.getResponseBody().write(result);
            exchange.close();
        });
        properties.setFallbackBaseUrl(properties.getBaseUrl() + "/fallback");
        properties.setFallbackApiKey("fallback-test-key");
        properties.setFallbackModel("backup");
        server.start();

        assertEquals("backup", client.json("/chat/completions", Map.of()).getString("model"));
        assertEquals(3, calls.get());
    }

    @Test
    void doesNotReplayAfterStreamingText() {
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/chat/completions", exchange -> {
            calls.incrementAndGet();
            byte[] result = "data: {\"choices\":[{\"delta\":{\"content\":\"已收到\"}}]}\n\n"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, result.length);
            exchange.getResponseBody().write(result);
            exchange.close();
        });
        server.start();
        StringBuilder text = new StringBuilder();
        assertThrows(Exception.class, () -> client.stream(List.of(), text::append));
        assertEquals("已收到", text.toString());
        assertEquals(1, calls.get());
    }

    @Test
    void cosineHandlesEmptyAndMismatchedVectors() {
        assertEquals(1, VectorSimilarity.cosine(List.of(1d, 2d), List.of(1d, 2d)), 0.00001);
        assertEquals(0, VectorSimilarity.cosine(List.of(0d), List.of(0d)));
        assertEquals(0, VectorSimilarity.cosine(List.of(1d), List.of(1d, 2d)));
    }
}
