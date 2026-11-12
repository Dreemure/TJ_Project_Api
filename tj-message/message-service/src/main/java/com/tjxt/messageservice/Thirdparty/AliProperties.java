package com.tjxt.messageservice.Thirdparty;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "tj.sms.ali")
public class AliProperties {

    private String accessId;

    private String accessSecret;
}

