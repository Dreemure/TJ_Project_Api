package com.tjxt.tjaigc.Client;

import com.alibaba.fastjson2.*;
import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjaigc.Support.AiUsage;
import com.tjxt.tjcommon.Exceptions.BadRequestException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/**
 * 调用兼容语音接口，完成文本转音频和音频转文字。
 */
@Component
@RequiredArgsConstructor
public class AudioClient {
    private final AiProperties properties;
    private final AiUsage usage;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    HttpRequest.Builder request(String base, String path, String key) {
        return HttpRequest.newBuilder(URI.create(base.replaceAll("/+$", "") + path))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + key);
    }

    /**
     * 向语音模型提交语音合成请求。
     *
     * @param text 待处理的输入文本
     * @return 生成或读取的二进制内容
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    public byte[] speech(String text) throws Exception {
        requireAudio();
        Map<String, Object> payload =
                Map.of(
                        "model",
                        properties.getSpeechModel(),
                        "input",
                        text,
                        "voice",
                        properties.getVoice(),
                        "response_format",
                        "mp3");
        HttpRequest request =
                request(properties.getAudioBaseUrl(), "/audio/speech", properties.getAudioApiKey())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(JSON.toJSONString(payload)))
                        .build();
        return send(request, HttpResponse.BodyHandlers.ofByteArray(), "speech", properties.getSpeechModel());
    }

    /**
     * 向语音模型提交音频转写请求。
     *
     * @param audio 传入的音频
     * @param filename 上传文件的原始文件名
     * @return 生成或查询得到的语音服务文本
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    public String transcribe(byte[] audio, String filename) throws Exception {
        requireAudio();
        String suffix =
                filename == null
                        ? "webm"
                        : filename.substring(filename.lastIndexOf('.') + 1)
                                .toLowerCase(java.util.Locale.ROOT);
        if (!Set.of("mp3", "mp4", "m4a", "wav", "webm", "ogg", "flac").contains(suffix)) {
            throw new BadRequestException("不支持该音频格式");
        }
        // 识别接口使用 multipart，模型名与音频文件分别作为表单项。
        String boundary = "tj" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(
                ("--"
                                + boundary
                                + "\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\n"
                                + properties.getTranscriptionModel()
                                + "\r\n--"
                                + boundary
                                + "\r\n"
                                + "Content-Disposition: form-data; name=\"file\"; filename=\"audio."
                                + suffix
                                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
        body.write(audio);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest request =
                request(
                                properties.getAudioBaseUrl(),
                                "/audio/transcriptions",
                                properties.getAudioApiKey())
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                        .build();
        String response = send(request, HttpResponse.BodyHandlers.ofString(), "transcription",
                properties.getTranscriptionModel());
        return JSON.parseObject(response).getString("text");
    }

    private <T> T send(HttpRequest request, HttpResponse.BodyHandler<T> handler, String operation, String model)
            throws Exception {
        long userId = usage.reserve(operation);
        long started = System.nanoTime();
        String result = "failed";
        try {
            var response = http.send(request, handler);
            if (response.statusCode() / 100 != 2) {
                throw new BadRequestException(503, "语音服务暂不可用，请稍后重试");
            }
            result = "success";
            return response.body();
        } catch (InterruptedException e) {
            result = "cancelled";
            throw e;
        } finally {
            usage.record(userId, operation, model, result, started, null);
        }
    }

    private void requireAudio() {
        if (properties.getAudioBaseUrl().isBlank() || properties.getAudioApiKey().isBlank())
            throw new BadRequestException("语音功能暂未启用，请联系管理员");
    }
}
