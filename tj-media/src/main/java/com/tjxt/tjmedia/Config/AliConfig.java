package com.tjxt.tjmedia.Config;

import com.aliyun.auth.credentials.Credential;
import com.aliyun.auth.credentials.provider.StaticCredentialProvider;
import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.credentials.StaticCredentialsProvider;
import com.aliyun.sdk.service.vod20170321.AsyncClient;
import com.tjxt.tjmedia.Storage.Ali.AliFileStorage;
import com.tjxt.tjmedia.Storage.Ali.AliMediaStorage;
import com.tjxt.tjmedia.Storage.IFileStorage;
import com.tjxt.tjmedia.Storage.IMediaStorage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * <p>
 * 阿里云（OSS V2 + VOD V2）存储相关 Bean 装配。
 * </p>
 * <p>
 * 普通文件走 OSS V2；视频媒资走上传凭证（VOD V2） + OSS V2 上传
 * </p>
 * <p>
 * 装配开关（与 {@link PlatformProperties} 同一套配置）：
 * {@code tj.platform.file=ALI} 决定 OSS 相关 Bean，{@code tj.platform.media=ALI} 决定 VOD 相关 Bean。
 * 注意这两个属性是<b>必需</b>的：{@code IFileStorage} / {@code IMediaStorage} 是服务层的必需依赖，
 * 不配就是服务启动即失败。
 * </p>
 */
@Configuration
@EnableConfigurationProperties(AliProperties.class)
public class AliConfig {

    /* ==================== OSS V2 客户端 ==================== */

    /**
     * 向 Spring 容器提供对象存储客户端。
     *
     * @param prop 组件初始化使用的阿里云配置
     * @return 对象存储客户端
     */
    @Bean
    @ConditionalOnProperty(prefix = "tj.platform", name = "file", havingValue = "ALI")
    public OSSClient aliOssClient(AliProperties prop) {
        AliProperties.OssProperties oss = prop.getOss();
        StaticCredentialsProvider credentialsProvider = new StaticCredentialsProvider(
                prop.getAccessId(),
                prop.getAccessKey()
        );
        return OSSClient.newBuilder()
                .credentialsProvider(credentialsProvider)
                .region(oss.getRegion())
                .endpoint(oss.getEndpoint())
                .build();
    }

    /**
     * 向 Spring 容器提供文件存储。
     *
     * @param aliOssClient 用于访问对象存储的依赖
     * @param prop 组件初始化使用的阿里云配置
     * @return 文件存储
     */
    @Bean
    @ConditionalOnProperty(prefix = "tj.platform", name = "file", havingValue = "ALI")
    public IFileStorage aliFileStorage(OSSClient aliOssClient, AliProperties prop) {
        return new AliFileStorage(aliOssClient, prop.getOss().getBucket());
    }

    /* ==================== VOD V2 客户端 ==================== */

    /**
     * 向 Spring 容器提供异步客户端。
     *
     * @param prop 组件初始化使用的阿里云配置
     * @return 异步客户端
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(prefix = "tj.platform", name = "media", havingValue = "ALI")
    public AsyncClient aliVodClient(AliProperties prop) {
        AliProperties.VodProperties vod = prop.getVod();
        // 1.静态凭证
        StaticCredentialProvider credentialProvider = StaticCredentialProvider.create(
                Credential.builder()
                        .accessKeyId(prop.getAccessId())
                        .accessKeySecret(prop.getAccessKey())
                        .build()
        );
        // 2.构建异步客户端，区域决定服务接入点（如 cn-shanghai -> vod.cn-shanghai.aliyuncs.com）
        return AsyncClient.builder()
                .credentialsProvider(credentialProvider)
                .region(vod.getRegionId())
                .build();
    }

    /* ==================== 媒资存储 ==================== */

    /**
     * 向 Spring 容器提供媒资存储。
     *
     * @param aliVodClient 用于访问异步的依赖
     * @param prop 组件初始化使用的阿里云配置
     * @return 媒资存储
     */
    @Bean
    @ConditionalOnProperty(prefix = "tj.platform", name = "media", havingValue = "ALI")
    public IMediaStorage aliMediaStorage(AsyncClient aliVodClient, AliProperties prop) {
        return new AliMediaStorage(aliVodClient, prop);
    }
}
