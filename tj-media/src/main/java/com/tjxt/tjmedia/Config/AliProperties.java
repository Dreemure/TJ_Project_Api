package com.tjxt.tjmedia.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "tj.ali")
public class AliProperties {

    /* 访问密钥 ID */
    private String accessId;
    /* 访问密钥 Secret */
    private String accessKey;

    private OssProperties oss;

    private VodProperties vod;

    @Data
    public static class OssProperties {
        /* 区域 */
        private String region;
        /* 域名 */
        private String endpoint;
        /* 桶名称 */
        private String bucket;
    }

    @Data
    public static class VodProperties {
        /* VOD 服务接入点，如 vod.cn-shanghai.aliyuncs.com */
        private String endpoint;
        /* 区域ID，如 cn-shanghai */
        private String regionId;
        /* 点播应用 ID（可选，一般无需设置） */
        private String appId;
        /* 播放密钥（控制台 URL 鉴权的主 Key），用于本地生成播放签名 */
        private String urlKey;
        /* 工作流ID（可选） */
        private String workflowId;
        /* 转码模板组ID（可选） */
        private String templateGroupId;
    }
}
