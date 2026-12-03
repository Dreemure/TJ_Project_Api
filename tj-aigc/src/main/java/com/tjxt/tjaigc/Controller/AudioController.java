package com.tjxt.tjaigc.Controller;

import com.tjxt.tjaigc.Service.IAudioService;
import com.tjxt.tjaigc.Support.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * 语音上传识别与回复朗读接口。
 */
@RestController
@RequestMapping("/audio")
@Tag(name = "助手语音")
@RequiredArgsConstructor
public class AudioController {
    private final IAudioService audioService;

    /**
     * 合成助手朗读音频。
     *
     * @param text 待处理的输入文本
     * @return 使用音频媒体类型返回的合成语音响应
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    @Operation(summary = "合成助手朗读音频")
    @PostMapping(value = "/tts-stream", produces = "audio/mpeg")
    public ResponseEntity<byte[]> speech(@RequestBody String text) throws Exception {
        CurrentUser.requireLogin();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("audio/mpeg"))
                .body(audioService.speech(text));
    }

    /**
     * 识别语音并转写文本。
     *
     * @param audioFile 客户端提交的上传文件
     * @return 音频文件中识别出的文字
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    @Operation(summary = "识别语音并转写文本")
    @PostMapping("/stt")
    public String transcribe(@RequestParam MultipartFile audioFile) throws Exception {
        CurrentUser.requireLogin();
        return audioService.transcribe(audioFile);
    }
}
