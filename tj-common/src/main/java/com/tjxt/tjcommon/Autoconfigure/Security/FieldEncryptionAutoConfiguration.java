package com.tjxt.tjcommon.Autoconfigure.Security;

import com.tjxt.tjcommon.Security.FieldEncryptionProperties;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import com.tjxt.tjcommon.Security.SensitiveFieldCryptoHolder;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@EnableConfigurationProperties(FieldEncryptionProperties.class)
public class FieldEncryptionAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public SensitiveFieldCrypto sensitiveFieldCrypto(FieldEncryptionProperties properties) {
        SensitiveFieldCrypto crypto = new SensitiveFieldCrypto(properties);
        SensitiveFieldCryptoHolder.configure(crypto);
        return crypto;
    }
}
