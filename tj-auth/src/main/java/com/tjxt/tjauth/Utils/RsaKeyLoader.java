package com.tjxt.tjauth.Utils;


import com.tjxt.tjauth.Config.AuthProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * RSA 密钥加载工具。
 * 职责：从 PEM 文件读取公钥/私钥，支持 classpath: 和 file: 两种前缀（也支持裸文件路径）。
 * 说明：
 *   - 只有显式开启 tj.auth.jwt.allow-default-key 时才允许使用 classpath 内置开发密钥，
 *     生产环境密钥缺失或不可读时直接启动失败
 *   - 私钥为 PKCS#8（BEGIN PRIVATE KEY），公钥为 X.509（BEGIN PUBLIC KEY）
 *
 * @author Dream
 */
@Slf4j
@Component
public class RsaKeyLoader {

    /** 内置默认私钥（仅供 local profile 开发环境使用） */
    private static final String DEFAULT_PRIVATE_KEY_LOCATION = "classpath:keys/private_key.pem";
    /** 内置默认公钥（仅供 local profile 开发环境使用） */
    private static final String DEFAULT_PUBLIC_KEY_LOCATION = "classpath:keys/public_key.pem";

    private final ResourceLoader resourceLoader;
    private final AuthProperties authProperties;

    /**
     * 初始化RSA键加载器所需的依赖与配置。
     *
     * @param resourceLoader 传入的resource加载器
     * @param authProperties 组件初始化使用的认证配置
     */
    public RsaKeyLoader(ResourceLoader resourceLoader, AuthProperties authProperties) {
        this.resourceLoader = resourceLoader;
        this.authProperties = authProperties;
    }

    /**
     * 加载私钥（PKCS#8 PEM）
     *
     * @param location 待处理内容的位置
     * @return private键
     */
    public PrivateKey loadPrivateKey(String location) {
        byte[] der = readDer(location, DEFAULT_PRIVATE_KEY_LOCATION, "私钥", "private-key-path");
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("解析私钥失败: " + location, e);
        }
    }

    /**
     * 加载公钥（X.509 PEM）
     *
     * @param location 待处理内容的位置
     * @return 公开键
     */
    public PublicKey loadPublicKey(String location) {
        byte[] der = readDer(location, DEFAULT_PUBLIC_KEY_LOCATION, "公钥", "public-key-path");
        try {
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("解析公钥失败: " + location, e);
        }
    }

    // ==================== 私有方法 ====================

    /**
     * 读取并把 PEM 解码为 DER 字节。
     *
     * @param location        配置的位置；为空时使用默认位置
     * @param defaultLocation 内置默认位置
     * @param type            密钥类型（仅用于日志）
     * @param configKey       tj.auth.jwt 下的配置项名（仅用于日志）
     */
    private byte[] readDer(String location, String defaultLocation, String type, String configKey) {
        if (StringUtils.hasText(location)) {
            if (defaultLocation.equals(location) && !authProperties.getJwt().isAllowDefaultKey()) {
                throw new IllegalStateException("当前环境禁止使用 classpath 内置" + type
                        + "，请改用 tj.auth.jwt." + configKey + " 指向挂载文件");
            }
            try {
                return decodePem(location);
            } catch (Exception e) {
                throw new IllegalStateException("加载" + type + "失败：" + location, e);
            }
        }
        if (!authProperties.getJwt().isAllowDefaultKey()) {
            throw new IllegalStateException("未配置 tj.auth.jwt." + configKey
                    + "，且当前环境禁止使用内置" + type);
        }
        log.warn("使用 classpath 内置开发{}：{}", type, defaultLocation);
        try {
            return decodePem(defaultLocation);
        } catch (Exception e) {
            throw new IllegalStateException("加载内置" + type + "失败：" + defaultLocation, e);
        }
    }

    /** 读取 PEM 文件，去掉头尾标记与空白后 Base64 解码 */
    private byte[] decodePem(String location) throws Exception {
        Resource resource = resourceLoader.getResource(location);
        if (!resource.exists()) {
            throw new IllegalStateException("密钥文件不存在: " + location);
        }
        String content;
        try (var in = resource.getInputStream()) {
            content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String base64 = content
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "")
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s", "");   // 去掉所有空白
        return Base64.getDecoder().decode(base64);
    }
}
