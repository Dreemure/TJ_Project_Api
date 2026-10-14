package com.tjxt.tjgateway.Config;

import com.tjxt.tjcommon.Constants.AuthConstants;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 网关认证鉴权配置。
 * 职责：绑定 tj.auth.* 配置，提供 SecurityWebFilterChain（白名单）、JWT 验签与路径级鉴权所需参数。
 * 说明：
 *   - 白名单 = 代码兜底（DEFAULT_EXCLUDE_PATH）+ 配置项（exclude-path），只增不减
 *     （老项目 tj-gateway 的 AuthProperties#afterPropertiesSet 也是代码内置默认白名单）
 *   - exclude-path 支持两种写法：纯路径（ant 风格，如 /auth/accounts/login）与 "METHOD:路径"（如 POST:/auth/accounts/login）
 *   - JWT 公钥默认通过服务发现从 auth 服务的 /jwks 拉取，也可用 public-key-path 指定本地 PEM
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "tj.auth")
public class AuthProperties {

    /**
     * 代码级兜底白名单（与配置取并集，只增不减）。
     * 目的：某环境 Nacos 配置未同步时，"必须公开"的登录/公钥/健康检查路径不会因为漏配而 401。
     *
     * <h3>⚠️ 这里的路径必须与**真实路由**一致，差一段就等于没有</h3>
     * <p>这份清单曾经写的是 `/auth/jwks`、`/auth/accounts/login` —— **少了 `/v2`**。
     * 而控制器实际是 {@code @RequestMapping("/v2/jwks")} / {@code @RequestMapping("/v2/accounts")}，
     * 网关在 StripPrefix 之前看到的是带 `/auth` 前缀的 `/auth/v2/**`。
     * 于是 {@code AntPathMatcher.match("/auth/jwks", "/auth/v2/jwks")} 恒为 false，
     * 这份"防 Nacos 漏配"的兜底**一条都不生效** —— 比没有更糟，因为它会让人以为有保护。</p>
     *
     * <p>后果本来会很严重：Nacos 配置一旦没同步，登录 / 刷新 / 取公钥全部 401，
     * 而取不到公钥意味着**所有 token 都验不了**，整站登不进去。改成 `/v2` 之后兜底才真正成立。</p>
     *
     * <p>对照清单在 {@code docker/nacos/gateway-service.yaml} 的 `tj.auth.exclude-path`，
     * 两者必须能对上（`GatewayWhitelistParityTest` 管的是那两份 yaml 之间的一致性，
     * 这里的常量另有 `DefaultExcludePathTest` 盯着）。</p>
     */
    public static final Set<String> DEFAULT_EXCLUDE_PATH = Set.of(
            "/error/**",
            "/actuator/**",
            "/favicon.ico",
            // 以下必须带 /v2：路由前缀不同请以 Nacos 的 exclude-path 为准（兜底项不会妨碍额外配置）
            "/auth/v2/jwks",
            "/auth/v2/accounts/login",
            "/auth/v2/accounts/admin/login",
            "/auth/v2/accounts/wx/login",
            "/auth/v2/accounts/refresh",
            "/auth/v2/accounts/admin/refresh",
            "/auth/v2/accounts/logout"
    );

    /** 免认证路径白名单，由 yml 配置。 */
    private Set<String> excludePath = new LinkedHashSet<>();

    /**
     * 最终白名单 = 代码兜底 + 配置项（并集）。
     * <p>与 SDK 的 AutoAuthProperties#getFinalExcludePath 风格保持一致。
     */
    public Set<String> getFinalExcludePath() {
        Set<String> result = new LinkedHashSet<>(DEFAULT_EXCLUDE_PATH);
        if (excludePath != null) {
            result.addAll(excludePath);
        }
        return result;
    }

    /** JWT 验签配置。 */
    private Jwt jwt = new Jwt();

    /** JWK 公钥加载配置。 */
    private Jwks jwks = new Jwks();

    /** 路径级鉴权配置（权限表 auth:privileges）。 */
    private Privilege privilege = new Privilege();

    @Getter
    @Setter
    public static class Privilege {

        /**
         * 是否开启路径级鉴权。
         * <p>true：非白名单请求除认证外，还要按权限表校验"方法+路径 → 角色"；
         * false：只做认证（白名单 + 登录校验），角色校验交给下游服务。
         */
        private boolean enabled = true;

        /** 权限缓存刷新间隔（先比对版本号，版本未变不重复读取数据）。 */
        private Duration refreshInterval = Duration.ofSeconds(20);

        /** 读取 Redis 的超时时间（超时/失败时保留上一次快照）。 */
        private Duration timeout = Duration.ofSeconds(3);
    }

    @Getter
    @Setter
    public static class Jwt {

        /**
         * 期望的 issuer；留空表示不校验 issuer。
         * <p>推荐与 auth 服务的 tj.auth.jwt.issuer 配置保持一致后填写，可防止其它系统签发的 token 混入。
         */
        private String issuer;

        /**
         * 可选：本地公钥 PEM 位置（file: 或 classpath: 前缀，也支持裸文件路径）。
         * <p>配置后网关直接用本地公钥验签，不再访问 auth 服务，适合离线/单机调试。
         */
        private String publicKeyPath;
    }

    @Getter
    @Setter
    public static class Jwks {

        /** 可选：直连 auth 服务的 JWK 地址（如 http://127.0.0.1:8080/jwks）；留空则通过服务发现定位。 */
        private String uri;

        /** auth 服务名（服务发现用）。 */
        private String serviceName = AuthConstants.AUTH_SERVICE_NAME;

        /** 公钥刷新间隔，用于支持 auth 服务密钥轮换。 */
        private Duration refreshInterval = Duration.ofMinutes(10);

        /** 拉取 /jwks 的请求超时时间。 */
        private Duration timeout = Duration.ofSeconds(5);
    }
}
