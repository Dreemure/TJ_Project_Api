package com.tjxt.tjauth.Config;

import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

/**
 * 认证配置属性（auth 服务专属）。
 * 职责：绑定 Nacos 中 auth-service.yaml 的 tj.auth.* 配置。
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.auth")
public class AuthProperties {

    /** JWT 相关配置 */
    private Jwt jwt = new Jwt();

    /** 请求头名称 */
    private Headers headers = new Headers();

    /** 无需认证的白名单路径 */
    private Set<String> excludePath = new HashSet<>();

    /** DPoP（RFC 9449）令牌绑定相关配置 */
    private Dpop dpop = new Dpop();

    /** 刷新端点限流配置 */
    private RefreshLimit refreshLimit = new RefreshLimit();

    /** 登录端点限流与失败锁定配置 */
    private LoginLimit loginLimit = new LoginLimit();

    /**
     * 承载 JWT 的签发或解析配置。
     */
    @Getter
    @Setter
    public static class Jwt {
        /** 私钥路径 */
        private String privateKeyPath;
        /** 公钥路径 */
        private String publicKeyPath;
        /** 允许使用 classpath 内置开发密钥，生产环境必须保持 false。 */
        private boolean allowDefaultKey = false;
        /** 算法（默认 RS256） */
        private String algorithm = "RS256";
        /** 签发者 */
        private String issuer = "tj-auth";
        /** Access Token 有效期 */
        private Duration tokenTtl = Duration.ofMinutes(30);
        /** Refresh Token 有效期 */
        private Duration refreshTtl = Duration.ofDays(7);
        private Duration rememberMeTtl = Duration.ofDays(7);
        /** true 强制刷新 Cookie 加 Secure；false 时按请求是否为 HTTPS 自动判定 */
        private boolean cookieSecure = false;
        /** 轮换过渡期使用的上一把公钥路径；配置后旧令牌仍可验签，完成轮换后删除 */
        private String previousPublicKeyPath;
    }

    /**
     * DPoP 校验配置。
     * <p>{@code required=true} 时登录/刷新必须携带 proof；{@code window-seconds} 是
     * proof 的 iat 允许偏移（同时也是 jti 防重放占位的 TTL）。</p>
     */
    @Getter
    @Setter
    public static class Dpop {
        /** 是否强制要求 DPoP proof（本地/测试可置 false） */
        private boolean required = true;
        /** proof 的 iat 时间窗（秒），同时作为 jti 防重放 TTL */
        private long windowSeconds = 300;
    }

    /**
     * 刷新端点限流（按 IP 与 refresh Cookie 双维度，固定窗口）。
     */
    @Getter
    @Setter
    public static class RefreshLimit {
        /** 是否启用 */
        private boolean enabled = true;
        /** 窗口秒数 */
        private long windowSeconds = 60;
        /** 每 IP 每窗口允许次数 */
        private int ipLimit = 60;
        /** 每 Cookie 每窗口允许次数 */
        private int cookieLimit = 12;
    }

    /**
     * 登录端点限流：IP 维度固定窗口计数；同账号失败次数达到阈值后临时锁定。
     */
    @Getter
    @Setter
    public static class LoginLimit {
        /** 是否启用 */
        private boolean enabled = true;
        /** IP 窗口秒数 */
        private long windowSeconds = 60;
        /** 每 IP 每窗口允许的登录尝试次数 */
        private int ipLimit = 30;
        /** 失败计数窗口秒数 */
        private long failWindowSeconds = 300;
        /** 窗口内允许的失败次数，达到后锁定 */
        private int failLimit = 5;
    }

    /**
     * 提供 JWT 使用的请求头常量。
     */
    @Getter
    @Setter
    public static class Headers {
        private String authorization = "Authorization";
        private String refresh = "Refresh";
    }
}
