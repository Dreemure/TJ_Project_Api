package com.tjxt.tjaigc.Service;

import org.springframework.web.multipart.MultipartFile;

/**
 * 语音合成和识别的业务入口。
 */
public interface IAudioService {
    /**
     * 将文本转换成语音音频。
     *
     * @param text 需要朗读的文本
     * @return 合成后的语音字节
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    byte[] speech(String text) throws Exception;

    /**
     * 将上传的语音音频转写成文本。
     *
     * @param audioFile 客户端提交的上传文件
     * @return 从音频中识别出的文字
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    String transcribe(MultipartFile audioFile) throws Exception;
}
