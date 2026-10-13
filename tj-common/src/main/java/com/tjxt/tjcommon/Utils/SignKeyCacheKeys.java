package com.tjxt.tjcommon.Utils;

/**
 * 请求签名公钥在 Redis 中的键名约定。
 *
 * <p>为什么把这个约定放进 {@code tj-common} 而不是各写各的：
 * <b>auth 服务写、网关读</b>，两端必须用完全一致的键名。
 * 各写一份字符串字面量的话，将来任何一方改动（比如加个环境前缀）都会**静默失效** ——
 * 表现为"验签全部失败但看不出原因"，而且两边的代码各自看都没问题。
 * 放在公共模块里，改名时编译器会强制两端一起改。</p>
 */
public final class SignKeyCacheKeys {

    /** 键前缀。带版本号便于将来结构升级时双写过渡 */
    private static final String PREFIX = "sign:key:v1:";

    private SignKeyCacheKeys() {
    }

    /**
     * 公钥缓存键。
     *
     * @param keyId 密钥标识
     * @return 形如 {@code sign:key:v1:k_7f3a91c2}
     */
    public static String publicKey(String keyId) {
        return PREFIX + keyId;
    }
}
