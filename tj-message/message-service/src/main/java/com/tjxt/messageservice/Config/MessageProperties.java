package com.tjxt.messageservice.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 承载{@code tj.message}的配置属性。
 */
@Data
@ConfigurationProperties(prefix = "tj.message")
public class MessageProperties {
    /**
     * 通知的最大有效期，默认1个月
     */
    private Integer noticeTtlMonths = 1;
    /**
     * 私信的最大有效期，默认6个月
     */
    private Integer messageTtlMonths = 6;
}

