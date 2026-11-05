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

/**
 * 调用兼容语音接口，完成文本转音频和音频转文字。
 */
@Component
@RequiredArgsConstructor
public class AudioClient {
    private final AiProperties properties;
    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    HttpRequest.Builder request(String base, String path, String key) {
        return HttpRequest.newBuilder(URI.create(base.replaceAll("/+$", "") + path))
                .timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + key);
    }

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
        var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() / 100 != 2) {
            throw new BadRequestException("语音合成失败");
        }
        return response.body();
    }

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
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            throw new BadRequestException("语音识别失败");
        }
        return JSON.parseObject(response.body()).getString("text");
    }

    private void requireAudio() {
        if (properties.getAudioBaseUrl().isBlank() || properties.getAudioApiKey().isBlank())
            throw new BadRequestException("语音功能暂未启用，请联系管理员");
    }
}
