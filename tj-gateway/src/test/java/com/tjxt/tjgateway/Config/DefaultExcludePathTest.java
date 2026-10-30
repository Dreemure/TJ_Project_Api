package com.tjxt.tjgateway.Config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 锁住"代码级兜底白名单必须能匹配真实路由"这个约束。
 *
 * <h3>为什么值得为它单独写一个测试</h3>
 * 这份兜底的作用是"某环境 Nacos 配置没同步时，登录/公钥这些必须公开的路径不会 401"。
 * 它曾经写的是 `/auth/jwks`、`/auth/accounts/login` —— **少了 `/v2`**，而控制器实际是
 * {@code @RequestMapping("/v2/accounts")}、{@code @RequestMapping("/v2/jwks")}，
 * 网关看到的是带 `/auth` 前缀的 `/auth/v2/**`。
 *
 * <p>于是 {@code AntPathMatcher} 一条都匹配不上 —— 这份兜底**完全失效**，而且：
 * 它不报错、不告警，跟配置项取并集之后看起来"白名单更长了"，
 * 单测里也从来没人断言过"它到底能不能匹配上真实路径"。
 * 这正是本项目里最该警惕的一类缺陷：**配错了不报错、只是静默不生效**。</p>
 *
 * <p>所以这里用**与运行时同一个匹配器**（{@link ExcludePathMatcher}，内部就是
 * Spring 的 {@code AntPathMatcher}）去断言真实路由确实被放行 —— 而不是去比对字符串字面量，
 * 那样改个写法就测不出来了。</p>
 */
class DefaultExcludePathTest {

    /** 必须被兜底放行的真实路径（网关视角，含 `/auth` 前缀、StripPrefix 之前） */
    private static final List<String> MUST_BE_PUBLIC = List.of(
            "/auth/v2/jwks",
            "/auth/v2/accounts/login",
            "/auth/v2/accounts/admin/login",
            "/auth/v2/accounts/wx/login",
            "/auth/v2/accounts/refresh",
            "/auth/v2/accounts/admin/refresh",
            "/auth/v2/accounts/logout",
            "/error",
            "/favicon.ico"
    );

    @Test
    @DisplayName("兜底白名单：每一条真实路由都必须被放行（少了 /v2 就会全红）")
    void fallbackMustMatchRealRoutes() {
        ExcludePathMatcher matcher = new ExcludePathMatcher(AuthProperties.DEFAULT_EXCLUDE_PATH);
        for (String path : MUST_BE_PUBLIC) {
            assertTrue(matcher.matches(null, path),
                    "兜底白名单没放行 " + path + " —— Nacos 漏配时这条路径会被 401。"
                            + "当前清单：" + AuthProperties.DEFAULT_EXCLUDE_PATH);
        }
    }

    @Test
    @DisplayName("兜底白名单：业务路径绝不能被误放行（兜底只能是\"必须公开\"的那些）")
    void fallbackMustNotOpenBusinessPaths() {
        ExcludePathMatcher matcher = new ExcludePathMatcher(AuthProperties.DEFAULT_EXCLUDE_PATH);
        for (String path : List.of(
                "/course/v2/courses",
                "/trade/v2/orders",
                "/user/v2/users/me",
                "/auth/v2/sign-keys",
                "/auth/v2/roles")) {
            assertFalse(matcher.matches(null, path),
                    "兜底白名单把业务路径也放行了：" + path + " —— 那等于免鉴权，是安全问题");
        }
    }

    @Test
    @DisplayName("负面对照：把 /v2 去掉后，上一条断言必须失败（证明测试不是空转）")
    void missingV2PrefixIsDetected() {
        // 复刻出问题的那版清单：确认它**确实**匹配不上 ——
        // 没有这条，"测试能抓住这个 bug"就只是我的一句声称
        ExcludePathMatcher broken = new ExcludePathMatcher(List.of(
                "/auth/jwks",
                "/auth/accounts/login"));
        assertFalse(broken.matches(null, "/auth/v2/jwks"),
                "少了 /v2 竟然也能匹配？那这个 bug 的成因判断就是错的");
        assertFalse(broken.matches(null, "/auth/v2/accounts/login"),
                "少了 /v2 竟然也能匹配？那这个 bug 的成因判断就是错的");
    }
}
