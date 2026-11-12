package com.tjxt.tjcommon.Security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 字段级加密配置。
 *
 * <p>主密钥用于 AES-256-GCM，盲索引密钥用于 HMAC-SHA256。
 * 两把密钥必须独立，不能由同一字符串直接派生。</p>
 */
@ConfigurationProperties(prefix = "tj.security.field-encryption")
public class FieldEncryptionProperties {

    private boolean enabled = false;
    private String key;
    private String blindIndexKey;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public String getBlindIndexKey() {
        return blindIndexKey;
    }

    public void setBlindIndexKey(String blindIndexKey) {
        this.blindIndexKey = blindIndexKey;
    }
}
