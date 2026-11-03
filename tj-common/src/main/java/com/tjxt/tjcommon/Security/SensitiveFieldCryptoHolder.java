package com.tjxt.tjcommon.Security;

/**
 * 供 MyBatis TypeHandler 获取 Spring 初始化后的加密实例。
 */
public final class SensitiveFieldCryptoHolder {

    private static volatile SensitiveFieldCrypto crypto;

    private SensitiveFieldCryptoHolder() {
    }

    public static void configure(SensitiveFieldCrypto instance) {
        crypto = instance;
    }

    public static SensitiveFieldCrypto get() {
        SensitiveFieldCrypto current = crypto;
        if (current == null) {
            throw new IllegalStateException("敏感字段加密组件尚未初始化");
        }
        return current;
    }
}
