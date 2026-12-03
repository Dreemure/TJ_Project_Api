package com.tjxt.tjgateway.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 请求签名验证配置（{@code tj.sign.*}）。
 *
 * <p>默认关闭。启用时通过 {@code include-paths} 选择需要验证请求签名的路径，
 * 并核对调用这些路径的客户端能否提供签名。小程序使用独立的 BFF 鉴权链路。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.sign")
public class SignProperties {

    /**
     * 是否启用请求签名验证。
     * <p>关闭时 {@code RequestSignFilter} 与 {@code SignKeyResolver} 这两个 Bean 都不会被创建
     * （两者用同一个 {@code @ConditionalOnProperty} 条件），所以关闭状态下**零开销**，
     * 不只是"跳过检查"。
     */
    private boolean enabled = false;

    /**
     * 时间戳允许的偏差（秒）。
     * <p>300 秒是常见取值：既能容忍移动端时钟的小幅漂移，又把重放窗口压到可接受范围。
     * 调小会因设备时钟不准而误拒，调大则放大重放风险。
     */
    private long timestampWindowSeconds = 300;

    /**
     * 需要验签的路径（Ant 风格）。
     * <p>为空表示"除下面排除的之外全部验签"。默认给一个保守的起点。
     */
    private Set<String> includePaths = new HashSet<>(List.of(
            "/search/**",
            "/course/**",
            "/learning/**",
            "/trade/**",
            "/pay/**"
    ));

    /**
     * 免验签的路径。
     * <p>登录类接口天然无法签名（此时客户端还没有登记密钥），必须排除。
     */
    private Set<String> excludePaths = new HashSet<>(List.of(
            "/auth/v2/accounts/login",
            "/auth/v2/accounts/admin/login",
            "/auth/v2/accounts/wx/login",
            "/auth/v2/accounts/refresh",
            "/auth/v2/accounts/admin/refresh",
            "/auth/v2/jwks",
            "/auth/v2/key",
            "/error/**",
            // 支付回调由第三方渠道发起，不可能带我们的签名头
            "/pay/notify/**",
            "/pay/v2/notify/**",
            // 文档与健康检查
            "/doc.html",
            "/webjars/**",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-resources/**",
            "/actuator/**",
            "/favicon.ico"
    ));


    /**
     * 公钥缓存有效期（秒）。
     * <p>验签是**每个请求**都要做的，每次都查库会成为瓶颈；缓存后既降载又降延迟。
     * 代价是"吊销密钥后最多还有这么久的窗口能通过验签"，
     * 所以这个值不宜大：300 秒是可接受的折中。
     */
    private long publicKeyCacheSeconds = 300;

    /** Ant 风格路径匹配器（线程安全，可复用） */
    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    /**
     * 判断一条请求是否需要验签。
     *
     * <p>顺序：先看方法（OPTIONS 预检请求必须放行，否则跨域直接失效），
     * 再看排除表，最后看包含表。</p>
     * @param path 传入的路径
     * @param method 要匹配的 HTTP 请求方法
     * @return 本次条件判断的结果
     */
    public boolean shouldVerify(String path, HttpMethod method) {
        if (!enabled) {
            return false;
        }
        // CORS 预检不带自定义头（浏览器规范限制），要求它签名是不可能的
        if (method == HttpMethod.OPTIONS) {
            return false;
        }
        if (matches(excludePaths, path)) {
            return false;
        }
        // includePaths 为空 = 全量验签（除排除项）
        return includePaths == null || includePaths.isEmpty() || matches(includePaths, path);
    }

    private boolean matches(Set<String> patterns, String path) {
        if (patterns == null || patterns.isEmpty()) {
            return false;
        }
        for (String pattern : patterns) {
            if (MATCHER.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }
}
