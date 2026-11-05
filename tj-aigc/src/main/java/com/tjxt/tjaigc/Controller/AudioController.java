package com.tjxt.tjaigc.Controller;

import com.tjxt.tjaigc.Service.IAudioService;
import com.tjxt.tjaigc.Support.CurrentUser;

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

    @PostMapping(value = "/tts-stream", produces = "audio/mpeg")
    public ResponseEntity<byte[]> speech(@RequestBody String text) throws Exception {
        CurrentUser.requireLogin();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("audio/mpeg"))
                .body(audioService.speech(text));
    }

    @PostMapping("/stt")
    public String transcribe(@RequestParam MultipartFile audioFile) throws Exception {
        CurrentUser.requireLogin();
        return audioService.transcribe(audioFile);
    }
}
