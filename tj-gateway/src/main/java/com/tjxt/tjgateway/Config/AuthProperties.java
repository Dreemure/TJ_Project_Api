package com.tjxt.tjgateway.Config;

import com.tjxt.tjcommon.Constants.AuthConstants;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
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
     * 代码级登录、公钥及健康检查白名单，与外部配置取并集。
     * <p>路径须匹配网关看到的真实前缀，变更时同步 YAML 并执行白名单测试。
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
            "/auth/v2/accounts/logout",
            "/auth/v2/accounts/admin/logout"
    );

    /** 免认证路径白名单，由 yml 配置。 */
    private Set<String> excludePath = new LinkedHashSet<>();

    /**
     * 最终白名单 = 代码兜底 + 配置项（并集）。
     * <p>与 SDK 的 AutoAuthProperties#getFinalExcludePath 风格保持一致。
     * @return 符合条件的finalexclude路径集合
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

    /**
     * 承载权限处理过程中的数据与约定。
     */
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

        /**
         * 敏感路径默认收紧：权限表未配置时，也按"方法 + 路径前缀 → 角色"判断，
         * 防止新增管理接口漏配权限后变成"登录即可访问"。
         */
        private List<SensitivePath> sensitivePaths = new ArrayList<>();
    }

    /**
     * 敏感路径默认规则：方法为空表示匹配所有方法。
     */
    @Getter
    @Setter
    public static class SensitivePath {

        /** HTTP 方法（可空，空表示任意方法）。 */
        private String method;

        /** 路径前缀（网关侧路径，含服务路由前缀）。 */
        private String prefix;

        /** 允许的角色 ID 列表。 */
        private List<Long> roleIds = new ArrayList<>();
    }

    /**
     * 承载 JWT 的签发或解析配置。
     */
    @Getter
    @Setter
    public static class Jwt {
        private String mpPublicKeyPath;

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

        /**
         * 可选：轮换过渡期的上一把公钥 PEM 位置；与 public-key-path 同时生效，旧令牌仍可验签。
         */
        private String previousPublicKeyPath;
    }

    /**
     * 承载JWKS处理过程中的数据与约定。
     */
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
