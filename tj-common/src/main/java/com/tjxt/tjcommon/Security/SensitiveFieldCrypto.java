package com.tjxt.tjcommon.Security;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 敏感字段加解密工具。
 *
 * <p>AES-256-GCM 每次加密使用随机 IV，因此同一手机号每次得到的密文不同。
 * 精确查询使用独立密钥计算的 HMAC-SHA256 盲索引，数据库不会保存明文或可逆的固定密文。</p>
 */
public class SensitiveFieldCrypto {

    private static final String PREFIX = "v1:";
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec encryptionKey;
    private final SecretKeySpec blindIndexKey;

    /**
     * 初始化敏感信息字段加密所需的依赖与配置。
     *
     * @param properties 可绑定的组件配置
     */
    public SensitiveFieldCrypto(FieldEncryptionProperties properties) {
        if (!properties.isEnabled()) {
            this.encryptionKey = null;
            this.blindIndexKey = null;
            return;
        }
        this.encryptionKey = decodeKey(properties.getKey(), "tj.security.field-encryption.key");
        this.blindIndexKey = decodeKey(
                properties.getBlindIndexKey(), "tj.security.field-encryption.blind-index-key");
    }

    /**
     * 将业务明文转换为当前字段加密格式的密文。
     *
     * @param plaintext 待加密的业务明文
     * @return 编码后的密文
     */
    public String encrypt(String plaintext) {
        if (plaintext == null) {
            return null;
        }
        if (encryptionKey == null) {
            throw new IllegalStateException("字段加密未启用，不能写入敏感字段");
        }
        try {
            byte[] iv = new byte[GCM_IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] payload = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, payload, 0, iv.length);
            System.arraycopy(encrypted, 0, payload, iv.length, encrypted.length);
            return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(payload);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("敏感字段加密失败", e);
        }
    }

    /**
     * 解密使用当前字段加密格式的密文。
     *
     * @param ciphertext 待解密的编码密文
     * @return 解密后的明文
     */
    public String decrypt(String ciphertext) {
        if (ciphertext == null) {
            return null;
        }
        if (!ciphertext.startsWith(PREFIX)) {
            throw new IllegalStateException("敏感字段不是受支持的密文格式");
        }
        if (encryptionKey == null) {
            throw new IllegalStateException("字段加密未启用，不能读取敏感字段");
        }
        try {
            byte[] payload = Base64.getUrlDecoder().decode(ciphertext.substring(PREFIX.length()));
            if (payload.length <= GCM_IV_BYTES) {
                throw new IllegalStateException("敏感字段密文长度非法");
            }
            byte[] iv = java.util.Arrays.copyOfRange(payload, 0, GCM_IV_BYTES);
            byte[] encrypted = java.util.Arrays.copyOfRange(payload, GCM_IV_BYTES, payload.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, encryptionKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("敏感字段解密失败", e);
        }
    }

    /**
     * 计算用于等值查询的盲索引。
     *
     * @param value 传入的值
     * @return 可以用于等值匹配的摘要
     */
    public String blindIndex(String value) {
        if (value == null) {
            return null;
        }
        if (blindIndexKey == null) {
            throw new IllegalStateException("盲索引密钥未配置");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(blindIndexKey);
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("敏感字段盲索引计算失败", e);
        }
    }

    private static SecretKeySpec decodeKey(String encoded, String propertyName) {
        if (encoded == null || encoded.isBlank()) {
            throw new IllegalStateException(propertyName + " 未配置");
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(propertyName + " 必须是 Base64 编码", e);
        }
        if (key.length != 32) {
            throw new IllegalStateException(propertyName + " 解码后必须是 32 字节");
        }
        return new SecretKeySpec(key, "AES");
    }
}
