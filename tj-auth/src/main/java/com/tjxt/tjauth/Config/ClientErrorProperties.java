package com.tjxt.tjauth.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 前端错误日志（client_error_log）保留期清理配置。
 * <p>前缀 {@code tj.client-error}，默认保留 30 天，每天 03:45 清理。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.client-error")
public class ClientErrorProperties {

    /** 保留天数，早于 now - retentionDays 的行会被删除。 */
    private int retentionDays = 30;

    /** 清理任务 cron（6 段带秒）。 */
    private String cleanupCron = "0 45 3 * * ?";

    /** 单批删除条数，避免一次删太多锁表。 */
    private int batchSize = 1000;

    /** 单次任务最多删除批数。 */
    private int maxBatchesPerRun = 100;

    /** 表行数指标的刷新间隔（毫秒），默认 5 分钟；每次清理结束后也会立即刷新。 */
    private long metricsRefreshMs = 300_000L;
}
