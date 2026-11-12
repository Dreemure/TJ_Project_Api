package com.tjxt.tjmedia.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@Data
@ConfigurationProperties(prefix = "tj.ali")
public class AliProperties {

    /* 访问密钥 ID */
    private String accessId;
    /* 访问密钥 Secret */
    private String accessKey;

    private OssProperties oss;

    private VodProperties vod;

    /* MNS：接收点播事件通知，用于转码完成后回写媒资信息 */
    private MnsProperties mns = new MnsProperties();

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

    @Data
    public static class MnsProperties {
        /* MNS 接入点，如 http://1234567890.mns.cn-shanghai.aliyuncs.com */
        private String endpoint;
        /* 点播事件通知投递到的队列名称 */
        private String queue;
        /* 需要处理的事件类型，默认只处理「全部清晰度转码完成」 */
        private List<String> eventTypes = List.of("TranscodeComplete");
        /* 单次批量拉取的最大消息条数，MNS 上限 16 */
        private int batchSize = 15;
        /* 长轮询等待时间，单位秒，取值 1~30 */
        private int waitSeconds = 20;
        /* 单条消息最大处理次数，超过后丢弃，避免脏消息无限重投 */
        private int maxRetry = 3;
        /* 是否开启点播事件通知消费 */
        private boolean enabled = true;
    }
}
