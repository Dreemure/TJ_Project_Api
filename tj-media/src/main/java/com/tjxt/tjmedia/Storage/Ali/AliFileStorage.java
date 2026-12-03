package com.tjxt.tjmedia.Storage.Ali;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.models.*;
import com.aliyun.sdk.service.oss2.transport.BinaryData;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.CommonException;
import com.tjxt.tjcommon.Utils.AssertUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjmedia.Storage.IFileStorage;
import lombok.extern.slf4j.Slf4j;

import java.io.InputStream;
import java.util.List;
import java.util.stream.Collectors;

import static com.tjxt.tjmedia.Enums.FileErrorInfo.Msg.*;

/**
 * 使用阿里云对象存储实现文件操作。
 */
@Slf4j
public class AliFileStorage implements IFileStorage {

    private final OSSClient ossClient;
    private final String bucketName;

    /**
     * 初始化阿里云文件存储所需的依赖与配置。
     *
     * @param aliOssClient 用于访问对象存储的依赖
     * @param bucketName 传入的bucket名称
     */
    public AliFileStorage(OSSClient aliOssClient, String bucketName) {
        this.ossClient = aliOssClient;
        this.bucketName = bucketName;
    }

    @Override
    public String uploadFile(String key, InputStream inputStream, long contentLength) {
        // 1.数据校验
        AssertUtils.isNotBlank(bucketName, BUCKET_NAME_IS_NULL);
        AssertUtils.isNotBlank(key, FILE_KEY_IS_NULL);
        AssertUtils.isNotNull(inputStream);
        try {
            // 2.构建 V2 上传请求
            PutObjectRequest request = PutObjectRequest.newBuilder()
                    .bucket(bucketName)
                    .key(key)
                    .body(BinaryData.fromStream(inputStream))
                    .contentLength((int) contentLength)
                    .build();
            // 3.上传
            PutObjectResult result = ossClient.putObject(request);
            // 4. V2 中获取 requestId 使用 requestId()
            return result.requestId();
        } catch (Exception e) {
            log.error("上传文件[{}]失败 ", key, e);
            throw new CommonException("上传文件失败!", e);
        }
    }

    @Override
    public InputStream downloadFile(String key) {
        AssertUtils.isNotBlank(bucketName, BUCKET_NAME_IS_NULL);
        AssertUtils.isNotBlank(key, FILE_KEY_IS_NULL);
        try {
            GetObjectRequest request = GetObjectRequest.newBuilder()
                    .bucket(bucketName)
                    .key(key)
                    .build();
            GetObjectResult result = ossClient.getObject(request);
            return result.body();   // V2 通过 body() 获取输入流
        } catch (Exception e) {
            log.error("下载文件[{}]时发生异常：", key, e);
            throw new CommonException("文件下载异常。", e);
        }
    }

    @Override
    public void deleteFile(String key) {
        AssertUtils.isNotBlank(bucketName, BUCKET_NAME_IS_NULL);
        AssertUtils.isNotBlank(key, FILE_KEY_IS_NULL);
        try {
            DeleteObjectRequest request = DeleteObjectRequest.newBuilder()
                    .bucket(bucketName)
                    .key(key)
                    .build();
            ossClient.deleteObject(request);
        } catch (Exception e) {
            log.error("删除文件[{}]时发生异常：", key, e);
            throw new CommonException("删除异常。", e);
        }
    }

    @Override
    public void deleteFiles(List<String> keys) {
        if (CollUtils.isEmpty(keys)) {
            return;
        }
        AssertUtils.isNotBlank(bucketName, BUCKET_NAME_IS_NULL);
        if (keys.size() > 1000) {
            throw new BadRequestException(FILE_KEY_TOO_MANY);
        }
        try {
            List<ObjectIdentifier> identifiers = keys.stream()
                    .map(k -> ObjectIdentifier.newBuilder().key(k).build())
                    .collect(Collectors.toList());

            Delete delete = Delete.newBuilder()
                    .objects(identifiers)
                    .build();

            // 1. 类名改为 DeleteMultipleObjectsRequest
            DeleteMultipleObjectsRequest request = DeleteMultipleObjectsRequest.newBuilder()
                    .bucket(bucketName)
                    .delete(delete)
                    .build();

            // 2. 方法名改为 deleteMultipleObjects
            ossClient.deleteMultipleObjects(request);
        } catch (Exception e) {
            log.error("批量删除文件[{}]时发生异常：", keys, e);
            throw new CommonException("删除异常。", e);
        }
    }
}