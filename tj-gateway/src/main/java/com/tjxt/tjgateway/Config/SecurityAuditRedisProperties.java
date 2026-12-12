package com.tjxt.tjgateway.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 网关安全审计事件发布配置（Redis Stream）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.audit.redis")
public class SecurityAuditRedisProperties {

    /** 是否启用事件发布。 */
    private boolean enabled = true;

    /** Stream key。 */
    private String streamKey = "audit:events";

    /** Stream 最大长度，0 表示不裁剪。 */
    private long maxLen = 10000;

    /** 每发布多少条裁剪一次。 */
    private int trimEvery = 100;
}
