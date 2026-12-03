package com.tjxt.tjcommon.Cache;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 绑定 Nacos 中 {@code shared-redis.yaml} 的 {@code tj.cache} 配置。
 *
 * <p>仓库中的配置模板位于 {@code docker/nacos/shared-redis.yaml}。
 * YAML 中已配置的项会覆盖字段默认值，省略的项会保留默认值。
 * 业务查询传入自己的有效期时，优先使用业务值。</p>
 */
@Getter
@ConfigurationProperties(prefix = "tj.cache")
public class CacheProperties {

    /** {@code enabled}，默认开启。关闭时仍可注入缓存组件，带查询回调的调用直接查数据源。 */
    @Setter
    private boolean enabled = true;

    /** {@code key-prefix}，统一加在业务 Key 前面的字符串，默认为 {@code tj:cache:v1:}。 */
    @Setter
    private String keyPrefix = "tj:cache:v1:";

    /** {@code default-ttl}，业务未指定有效期时使用的基础 TTL，默认 10 分钟。 */
    @Setter
    private Duration defaultTtl = Duration.ofMinutes(10);

    /** {@code null-ttl}，业务未指定空值有效期时使用的基础 TTL，默认 45 秒。 */
    @Setter
    private Duration nullTtl = Duration.ofSeconds(45);

    /** {@code ttl-jitter-ratio}，基础 TTL 的随机浮动比例，默认 {@code 0.2} 表示上下浮动 20%。 */
    private double ttlJitterRatio = 0.2;

    /** {@code rebuild-lock-wait}，等待获取重建锁和等待缓存回填时各自使用的等待时间，默认 2 秒。 */
    @Setter
    private Duration rebuildLockWait = Duration.ofSeconds(2);

    /** {@code rebuild-lock-lease}，重建锁获取后自动释放的时间，默认 10 秒。 */
    @Setter
    private Duration rebuildLockLease = Duration.ofSeconds(10);

    /**
     * 设置 TTL 的随机浮动比例。
     *
     * @param ttlJitterRatio YAML 配置的小数比例，有效范围为 {@code [0, 0.5]}，超出时取最近的边界
     */
    public void setTtlJitterRatio(double ttlJitterRatio) {
        this.ttlJitterRatio = Math.clamp(ttlJitterRatio, 0, 0.5);
    }

}
