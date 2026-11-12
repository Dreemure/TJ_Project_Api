package com.tjxt.tjaigc.Service.Impl;

import com.tjxt.tjaigc.Client.AudioClient;
import com.tjxt.tjaigc.Support.AiContentGuard;
import com.tjxt.tjaigc.Service.IAudioService;
import com.tjxt.tjcommon.Exceptions.BadRequestException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 校验文本与音频大小，再交给语音客户端处理。
 */
@Service
@RequiredArgsConstructor
public class AudioServiceImpl implements IAudioService {
    private final AudioClient audioClient;
    private final AiContentGuard guard;

    @Override
    public byte[] speech(String text) throws Exception {
        if (text.isBlank() || text.length() > 4000) {
            throw new BadRequestException("文本须为 1 至 4000 字");
        }
        return audioClient.speech(guard.input(text));
    }

    @Override
    public String transcribe(MultipartFile audioFile) throws Exception {
        if (audioFile.isEmpty() || audioFile.getSize() > 10 * 1024 * 1024) {
            throw new BadRequestException("音频须在 10 MB 以内");
        }
        String result = audioClient.transcribe(audioFile.getBytes(), audioFile.getOriginalFilename());
        if (result == null) throw new BadRequestException("语音识别未返回文字");
        return guard.clean(result);
    }
}
