package com.tjxt.tjaigc.Client;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjaigc.Support.AiUsage;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

/** 调用兼容模型接口，处理短暂故障、备用模型和流式中断。 */
@Component
@RequiredArgsConstructor
public class ModelClient {
    private static final String CHAT = "/chat/completions";
    private static final int PRIMARY_ATTEMPTS = 3;
    private final AiProperties properties;
    private final AiUsage usage;
    private final Circuit chatCircuit = new Circuit();
    private final Circuit embeddingCircuit = new Circuit();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    /**
     * 校验模型服务已配置。
     */
    public void requireConfigured() {
        if (properties.getApiKey().isBlank() || properties.getBaseUrl().isBlank()) {
            throw new BadRequestException("学习助手暂未启用，请联系管理员");
        }
    }

    /**
     * 向模型发起结构化 JSON 生成请求。
     *
     * @param path 传入的路径
     * @param body 传入的内容
     * @return JSONobject
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    public JSONObject json(String path, Object body) throws Exception {
        boolean embedding = "/embeddings".equals(path);
        String input = JSON.toJSONString(body);
        return invoke(embedding ? "embedding" : "chat", embedding, estimate(input, !embedding), (provider, report) -> {
            Map<String, Object> payload = new LinkedHashMap<>(JSON.parseObject(input));
            if (!embedding) {
                payload.put("model", provider.model());
                payload.put("max_tokens", Math.max(1, properties.getMaxOutputTokens()));
                if (!provider.baseUrl().equals(properties.getBaseUrl())) payload.remove("enable_thinking");
            }
            var response = http.send(request(provider, path, payload, properties.getRequestTimeoutSeconds()),
                    HttpResponse.BodyHandlers.ofString());
            checkStatus(response.statusCode());
            JSONObject result = JSON.parseObject(response.body());
            report.tokens = result.getJSONObject("usage");
            return result;
        });
    }

    /**
     * 向模型请求生成待执行计划。
     *
     * @param messages 待添加或处理的消息列表
     * @param tools 本轮模型可调用的工具定义列表
     * @return JSONobject
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    public JSONObject plan(List<Map<String, Object>> messages, List<Map<String, Object>> tools)
            throws Exception {
        return json(CHAT, Map.of("messages", messages, "tools", tools, "stream", false, "enable_thinking", false))
                .getJSONArray("choices").getJSONObject(0).getJSONObject("message");
    }

    /**
     * 调用模型生成流式回复。
     *
     * @param messages 待添加或处理的消息列表
     * @param text 待处理的输入文本
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    public void stream(List<Map<String, Object>> messages, Consumer<String> text) throws Exception {
        invoke("stream", false, estimate(JSON.toJSONString(messages), true), (provider, report) -> {
            Map<String, Object> payload = new LinkedHashMap<>(Map.of("model", provider.model(),
                    "messages", messages, "stream", true,
                    "max_tokens", Math.max(1, properties.getMaxOutputTokens())));
            if (provider.baseUrl().equals(properties.getBaseUrl())) payload.put("enable_thinking", false);
            if (properties.isIncludeStreamUsage()) {
                payload.put("stream_options", Map.of("include_usage", true));
            }
            var response = http.send(request(provider, CHAT, payload, properties.getStreamTimeoutSeconds()),
                    HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                checkStatus(response.statusCode());
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (!line.startsWith("data:")) continue;
                        String data = line.substring(5).strip();
                        if (data.equals("[DONE]")) return null;
                        if (data.isEmpty()) continue;
                        JSONObject chunk = JSON.parseObject(data);
                        if (chunk.containsKey("error")) throw new ProviderFailure(false);
                        JSONObject tokens = chunk.getJSONObject("usage");
                        if (tokens != null) report.tokens = tokens;
                        JSONArray choices = chunk.getJSONArray("choices");
                        if (choices == null || choices.isEmpty()) continue;
                        JSONObject delta = choices.getJSONObject(0).getJSONObject("delta");
                        String content = delta == null ? null : delta.getString("content");
                        if (content != null && !content.isEmpty()) {
                            report.emitted = true;
                            text.accept(content);
                        }
                    }
                    throw new IOException("模型连接中断");
                }
            }
        });
    }

    /**
     * 将文本转换为模型生成的向量表示。
     *
     * @param text 待处理的输入文本
     * @return 符合条件的embed列表
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    public List<Double> embed(String text) throws Exception {
        return json("/embeddings", Map.of("model", properties.getEmbeddingModel(), "input", text))
                .getJSONArray("data").getJSONObject(0).getJSONArray("embedding").toJavaList(Double.class);
    }

    private HttpRequest request(Provider provider, String path, Object payload, int timeoutSeconds) {
        return HttpRequest.newBuilder(URI.create(provider.baseUrl().replaceAll("/+$", "") + path))
                .timeout(Duration.ofSeconds(Math.max(1, timeoutSeconds)))
                .header("Authorization", "Bearer " + provider.key())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.toJSONString(payload))).build();
    }

    private long estimate(String payload, boolean includesReply) {
        return payload.getBytes(StandardCharsets.UTF_8).length
                + (includesReply ? Math.max(1, properties.getMaxOutputTokens()) : 0);
    }

    private <T> T invoke(String operation, boolean embedding, long estimate, Attempt<T> attempt) throws Exception {
        requireConfigured();
        Provider primary = new Provider(properties.getBaseUrl(), properties.getApiKey(),
                embedding ? properties.getEmbeddingModel() : properties.getModel());
        Circuit circuit = embedding ? embeddingCircuit : chatCircuit;
        if (circuit.available()) {
            for (int retry = 0; retry < PRIMARY_ATTEMPTS; retry++) {
                Report report = new Report();
                try {
                    T value = run(operation, primary, estimate, attempt, report);
                    circuit.success();
                    return value;
                } catch (IOException e) {
                    if (e instanceof ProviderFailure failure && !failure.transientFailure) {
                        throw unavailable(report);
                    }
                    circuit.failure();
                    if (report.emitted) throw unavailable(report);
                    if (retry + 1 < PRIMARY_ATTEMPTS && circuit.available()) Thread.sleep(250L << retry);
                    else break;
                }
            }
        }
        if (!embedding && !properties.getFallbackBaseUrl().isBlank()
                && !properties.getFallbackApiKey().isBlank() && !properties.getFallbackModel().isBlank()) {
            Report report = new Report();
            try {
                return run(operation, new Provider(properties.getFallbackBaseUrl(), properties.getFallbackApiKey(),
                        properties.getFallbackModel()), estimate, attempt, report);
            } catch (IOException e) {
                throw unavailable(report);
            }
        }
        throw unavailable(new Report());
    }

    private <T> T run(String operation, Provider provider, long estimate, Attempt<T> attempt, Report report)
            throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        long userId = usage.reserve(operation, estimate);
        long started = System.nanoTime();
        String result = "failed";
        try {
            T response = attempt.call(provider, report);
            result = "success";
            return response;
        } catch (InterruptedException | CancellationException e) {
            result = "cancelled";
            throw e;
        } finally {
            usage.record(userId, operation, provider.model(), result, started, report.tokens);
        }
    }

    private static void checkStatus(int status) throws ProviderFailure {
        if (status / 100 != 2) {
            throw new ProviderFailure(status == 408 || status == 429 || status >= 500);
        }
    }

    private static BadRequestException unavailable(Report report) {
        return new BadRequestException(503, report.emitted
                ? "模型连接中断，已收到的回复可能不完整" : "模型服务暂不可用，请稍后重试");
    }

    private interface Attempt<T> {
        T call(Provider provider, Report report) throws Exception;
    }

    private record Provider(String baseUrl, String key, String model) {}

    private static final class Report {
        private boolean emitted;
        private JSONObject tokens;
    }

    private static final class ProviderFailure extends IOException {
        private final boolean transientFailure;

        private ProviderFailure(boolean transientFailure) {
            this.transientFailure = transientFailure;
        }
    }

    private static final class Circuit {
        private int failures;
        private long openUntil;

        synchronized boolean available() {
            return openUntil == 0 || System.nanoTime() - openUntil >= 0;
        }

        synchronized void success() {
            failures = 0;
            openUntil = 0;
        }

        synchronized void failure() {
            if (++failures >= 3) {
                openUntil = System.nanoTime() + Duration.ofSeconds(30).toNanos();
                failures = 0;
            }
        }
    }
}
