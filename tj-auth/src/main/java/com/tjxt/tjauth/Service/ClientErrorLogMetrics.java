package com.tjxt.tjauth.Service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 前端错误日志表规模指标。
 * <p>
 * {@code client_error_log} 没有上限，只能靠保留期清理控制规模，因此暴露两个指标便于 Grafana 观察：
 * <ul>
 *   <li>{@code tj.client.error.rows}：表当前总行数（Gauge，定时刷新，抓取时不查库）；</li>
 *   <li>{@code tj.client.error.cleanup.deleted}：保留期清理累计删除行数（Counter）。</li>
 * </ul>
 * 刷新任务用 fixedDelay 且首次延后 30 秒，失败只记 WARN，不影响启动与其他请求。
 */
@Slf4j
@Component
public class ClientErrorLogMetrics {

    /** 表当前总行数指标名。 */
    public static final String ROWS_GAUGE = "tj.client.error.rows";

    /** 清理累计删除行数指标名。 */
    public static final String CLEANUP_DELETED_COUNTER = "tj.client.error.cleanup.deleted";

    /** 首次刷新延后 30 秒，避免启动阶段抢数据库连接。 */
    private static final String INITIAL_DELAY_MS = "30000";

    private final IClientErrorLogService clientErrorLogService;

    /** 缓存的行数，Gauge 只读这里，抓取时不会触发 SQL。 */
    private final AtomicLong rows = new AtomicLong();

    private final Counter cleanupDeleted;

    /**
     * @param clientErrorLogService 前端错误日志服务
     * @param meterRegistry         Micrometer 注册表
     */
    public ClientErrorLogMetrics(IClientErrorLogService clientErrorLogService, MeterRegistry meterRegistry) {
        this.clientErrorLogService = clientErrorLogService;
        Gauge.builder(ROWS_GAUGE, rows, value -> value.get())
                .description("client_error_log 表当前行数")
                .register(meterRegistry);
        this.cleanupDeleted = Counter.builder(CLEANUP_DELETED_COUNTER)
                .description("保留期清理累计删除的前端错误日志行数")
                .register(meterRegistry);
    }

    /**
     * 定时刷新表总行数，默认每 5 分钟一次（每次是精确 {@code COUNT(*)}，量级大时可调大间隔）。
     */
    @Scheduled(fixedDelayString = "${tj.client-error.metrics-refresh-ms:300000}",
            initialDelayString = INITIAL_DELAY_MS)
    public void refreshRows() {
        try {
            rows.set(clientErrorLogService.countAll());
        } catch (RuntimeException e) {
            // 指标刷新是旁路能力，查库失败只告警，保留上一次的值
            log.warn("刷新 client_error_log 总行数失败", e);
        }
    }

    /**
     * 清理任务结束后调用：累计删除量并立即刷新表行数。
     *
     * @param deleted 本次清理删除的行数
     */
    public void recordCleanup(long deleted) {
        if (deleted > 0) {
            cleanupDeleted.increment(deleted);
        }
        refreshRows();
    }

    /**
     * 当前缓存的行数（测试/排查用）。
     *
     * @return 最近一次刷新的表行数
     */
    public long cachedRows() {
        return rows.get();
    }
}
