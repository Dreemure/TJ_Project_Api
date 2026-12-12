package com.tjxt.tjauth.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 审计落库、清理与 Redis 消费配置。
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.audit")
public class AuditProperties {

    private Retention retention = new Retention();
    private Writer writer = new Writer();
    private Redis redis = new Redis();

    @Data
    public static class Retention {

        /** 保留天数。 */
        private int days = 30;

        /** 清理任务 cron。 */
        private String cleanupCron = "0 30 3 * * ?";

        /** 单批删除条数。 */
        private int batchSize = 1000;

        /** 单次任务最多删除批数。 */
        private int maxBatchesPerRun = 100;
    }

    @Data
    public static class Writer {

        /** 本地事件队列容量。 */
        private int queueCapacity = 2000;

        /** 单次落库条数。 */
        private int batchSize = 200;

        /** 队列刷新间隔（毫秒）。 */
        private long flushIntervalMs = 2000;
    }

    @Data
    public static class Redis {

        /** 是否消费网关发布的事件。 */
        private boolean enabled = true;

        /** Stream key。 */
        private String streamKey = "audit:events";

        /** 消费组。 */
        private String group = "audit-writers";

        /** 单次读取条数。 */
        private int batchSize = 100;

        /** 阻塞读超时（毫秒）。 */
        private long blockTimeoutMs = 200;

        /** 轮询间隔（毫秒）。 */
        private long pollIntervalMs = 1000;

        /** 未确认消息的认领空闲时间（秒）。 */
        private int pendingIdleSeconds = 120;
    }
}
