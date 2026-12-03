package com.tjxt.tjmedia.Storage;

import com.tjxt.tjmedia.Entity.Media;

import java.io.InputStream;
import java.util.List;

/**
 * 定义媒资上传及播放凭证等存储操作。
 */
public interface IMediaStorage {

    /**
     * 获取临时上传授权签名
     * @return 签名信息
     */
    String getUploadSignature();

    /**
     * 获取临时上传授权签名
     * @param fieldId 视频文件id
     * @param userId 查看视频的用户的id，用于生成水印
     * @param freeExpire  免费试看时长，null则表示不限制时长
     * @return 签名信息
     */
    String getPlaySignature(String fieldId,Long userId, Integer freeExpire);

    /**
     * 获取视频的基础播放地址（不含会过期的鉴权参数）。
     * <p>服务端把 {@link #getPlaySignature} 的签名串拼到它后面即可下发完整可播放地址；
     * 前端也可以自行拼接。</p>
     *
     * @param fileId 视频文件唯一标识
     * @return 不含 auth_key 的基础播放地址；媒资尚未转码完成时返回 null
     */
    String getBasePlayUrl(String fileId);

    /**
     * 上传文件
     * @param filename 文件名称（a.mp4)
     * @param inputStream 文件流
     * @return requestId
     * @param contentLength 内容字节数
     */
    MediaUploadResult uploadFile(String filename, InputStream inputStream, long contentLength);

    /**
     * 删除指定文件
     * @param fileId 文件唯一标识
     */
    void deleteFile(String fileId);

    /**
     * 删除指定文件
     * @param fileIds 文件唯一标识的集合
     */
    void deleteFiles(List<String> fileIds);

    /**
     * 根据fileId查询文件信息
     * @param fileIds 多个文件标示
     * @return 文件信息列表
     */
    List<Media> queryMediaInfos(String ... fileIds);
}

