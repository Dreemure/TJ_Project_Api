package com.tjxt.messageservice.Thirdparty;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 承载{@code tj.sms.ali}的配置属性。
 */
@Data
@ConfigurationProperties(prefix = "tj.sms.ali")
public class AliProperties {

    private String accessId;

    private String accessSecret;
}

