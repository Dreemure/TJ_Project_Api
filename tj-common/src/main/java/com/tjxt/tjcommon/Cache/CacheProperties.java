package com.tjxt.tjcommon.Cache;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Redis 缓存的通用策略配置。
 *
 * <p>业务 key 各自传入有效期，这里只提供安全兜底，避免某个缓存忘记配置 TTL
 * 后永久驻留。</p>
 */
@ConfigurationProperties(prefix = "tj.cache")
public class CacheProperties {

    private boolean enabled = true;
    private String keyPrefix = "tj:cache:v1:";
    private Duration defaultTtl = Duration.ofMinutes(10);
    private Duration nullTtl = Duration.ofSeconds(45);
    private double ttlJitterRatio = 0.2;
    private Duration rebuildLockWait = Duration.ofSeconds(2);
    private Duration rebuildLockLease = Duration.ofSeconds(10);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    public void setKeyPrefix(String keyPrefix) {
        this.keyPrefix = keyPrefix;
    }

    public Duration getDefaultTtl() {
        return defaultTtl;
    }

    public void setDefaultTtl(Duration defaultTtl) {
        this.defaultTtl = defaultTtl;
    }

    public Duration getNullTtl() {
        return nullTtl;
    }

    public void setNullTtl(Duration nullTtl) {
        this.nullTtl = nullTtl;
    }

    public double getTtlJitterRatio() {
        return ttlJitterRatio;
    }

    public void setTtlJitterRatio(double ttlJitterRatio) {
        this.ttlJitterRatio = Math.max(0, Math.min(0.5, ttlJitterRatio));
    }

    public Duration getRebuildLockWait() {
        return rebuildLockWait;
    }

    public void setRebuildLockWait(Duration rebuildLockWait) {
        this.rebuildLockWait = rebuildLockWait;
    }

    public Duration getRebuildLockLease() {
        return rebuildLockLease;
    }

    public void setRebuildLockLease(Duration rebuildLockLease) {
        this.rebuildLockLease = rebuildLockLease;
    }
}
