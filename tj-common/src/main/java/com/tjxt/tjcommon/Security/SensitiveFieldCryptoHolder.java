package com.tjxt.tjcommon.Security;

/**
 * 供 MyBatis TypeHandler 获取 Spring 初始化后的加密实例。
 */
public final class SensitiveFieldCryptoHolder {

    private static volatile SensitiveFieldCrypto crypto;

    private SensitiveFieldCryptoHolder() {
    }

    /**
     * 替换供字段处理器使用的加密组件。
     *
     * @param instance 要注册的组件实例
     */
    public static void configure(SensitiveFieldCrypto instance) {
        crypto = instance;
    }

    /**
     * 获取当前配置的字段加密组件。
     *
     * @return 敏感信息字段加密
     */
    public static SensitiveFieldCrypto get() {
        SensitiveFieldCrypto current = crypto;
        if (current == null) {
            throw new IllegalStateException("敏感字段加密组件尚未初始化");
        }
        return current;
    }
}
