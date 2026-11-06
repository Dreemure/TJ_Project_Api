package com.tjxt.tjaigc.Client;

import com.alibaba.fastjson2.*;
import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjcommon.Exceptions.BadRequestException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;

/**
 * 调用文本模型，处理工具选择、流式回复和文本向量化。
 */
@Component
@RequiredArgsConstructor
public class ModelClient {
    private final AiProperties properties;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    public void requireConfigured() {
        if (properties.getApiKey().isBlank()) {
            throw new BadRequestException("学习助手暂未启用，请联系管理员");
        }
    }

    HttpRequest.Builder request(String base, String path, String key) {
        return request(base, path, key, properties.getRequestTimeoutSeconds());
    }

    HttpRequest.Builder request(String base, String path, String key, int timeoutSeconds) {
        return HttpRequest.newBuilder(URI.create(base.replaceAll("/+$", "") + path))
                .timeout(Duration.ofSeconds(Math.max(1, timeoutSeconds)))
                .header("Authorization", "Bearer " + key);
    }

    public JSONObject json(String path, Object body) throws Exception {
        requireConfigured();
        String payload = JSON.toJSONString(body);
        HttpRequest request =
                request(properties.getBaseUrl(), path, properties.getApiKey())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(payload))
                        .build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            throw new BadRequestException("模型服务暂不可用（" + response.statusCode() + "）");
        }
        return JSON.parseObject(response.body());
    }

    public JSONObject plan(List<Map<String, Object>> messages, List<Map<String, Object>> tools)
            throws Exception {
        return json(
                        "/chat/completions",
                        Map.of(
                                "model",
                                properties.getModel(),
                                "messages",
                                messages,
                                "tools",
                                tools,
                                "stream",
                                false,
                                "enable_thinking",
                                false))
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message");
    }

    public void stream(List<Map<String, Object>> messages, Consumer<String> text) throws Exception {
        requireConfigured();
        Map<String, Object> payload =
                Map.of(
                        "model",
                        properties.getModel(),
                        "messages",
                        messages,
                        "stream",
                        true,
                        "enable_thinking",
                        false);
        HttpRequest request =
                request(
                                properties.getBaseUrl(),
                                "/chat/completions",
                                properties.getApiKey(),
                                properties.getStreamTimeoutSeconds())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(JSON.toJSONString(payload)))
                        .build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            if (response.statusCode() / 100 != 2) {
                throw new BadRequestException("模型服务暂不可用（" + response.statusCode() + "）");
            }
            try (BufferedReader reader =
                    new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    String data = line.substring(5).strip();
                    // 只有收到结束标记才算正常完成，提前断流按失败处理。
                    if (data.equals("[DONE]")) {
                        return;
                    }
                    JSONObject chunk = JSON.parseObject(data);
                    if (chunk.containsKey("error")) {
                        throw new BadRequestException("模型生成失败");
                    }
                    JSONArray choices = chunk.getJSONArray("choices");
                    if (choices == null || choices.isEmpty()) {
                        continue;
                    }
                    String content =
                            choices.getJSONObject(0).getJSONObject("delta").getString("content");
                    if (content != null) text.accept(content);
                }
                throw new BadRequestException("模型连接中断，回复可能不完整");
            }
        }
    }

    public List<Double> embed(String text) throws Exception {
        JSONObject result =
                json("/embeddings", Map.of("model", properties.getEmbeddingModel(), "input", text));
        return result.getJSONArray("data")
                .getJSONObject(0)
                .getJSONArray("embedding")
                .toJavaList(Double.class);
    }
}
