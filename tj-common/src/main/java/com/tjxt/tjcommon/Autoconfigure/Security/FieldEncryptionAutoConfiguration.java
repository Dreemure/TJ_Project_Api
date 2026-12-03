package com.tjxt.tjcommon.Autoconfigure.Security;

import com.tjxt.tjcommon.Security.FieldEncryptionProperties;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import com.tjxt.tjcommon.Security.SensitiveFieldCryptoHolder;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * 装配字段加密组件并向字段处理器提供实例。
 */
@AutoConfiguration
@EnableConfigurationProperties(FieldEncryptionProperties.class)
public class FieldEncryptionAutoConfiguration {

    /**
     * 向 Spring 容器提供敏感信息字段加密。
     *
     * @param properties 可绑定的组件配置
     * @return 敏感信息字段加密
     */
    @Bean
    @ConditionalOnMissingBean
    public SensitiveFieldCrypto sensitiveFieldCrypto(FieldEncryptionProperties properties) {
        SensitiveFieldCrypto crypto = new SensitiveFieldCrypto(properties);
        SensitiveFieldCryptoHolder.configure(crypto);
        return crypto;
    }
}
