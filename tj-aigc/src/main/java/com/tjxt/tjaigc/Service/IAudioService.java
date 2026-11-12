package com.tjxt.tjaigc.Service;

import org.springframework.web.multipart.MultipartFile;

/**
 * 语音合成和识别的业务入口。
 */
public interface IAudioService {
    byte[] speech(String text) throws Exception;

    String transcribe(MultipartFile audioFile) throws Exception;
}
