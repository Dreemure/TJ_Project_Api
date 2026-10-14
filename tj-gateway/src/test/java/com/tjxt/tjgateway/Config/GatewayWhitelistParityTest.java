package com.tjxt.tjgateway.Config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 网关免认证白名单的**两份副本必须逐条一致**。
 *
 * <p>背景：这份白名单存在两份 —— {@code tj-gateway/src/main/resources/application.yaml}（本地单机用）
 * 与 {@code docker/nacos/gateway-service.yaml}（有 Nacos 时生效）。</p>
 *
 * <p>⚠️ 为什么这值得一条测试：集合属性在 Spring Boot 里**不做跨来源合并**，
 * 绑定集合时只会用"优先级最高、且定义了该集合的那个来源"，另一份里的额外条目**不会被追加进来**
 * （已实测：高优先级 2 条 + 低优先级 4 条 → 绑定结果就是那 2 条）。
 * 也就是说两份不一致时**不报错、不告警**，只会在某一种环境下静默地少放行几条路径。
 * 这个文件历史上就漏过 6 条（验证码登录、注册、改密、支付回调），
 * 后果是"用户付了钱但订单一直待支付"（渠道回调被 401 挡掉）—— 排查起来完全不指向这里。</p>
 *
 * <p>顺带也把两份 YAML 的语法解析覆盖了（用的是 Spring Boot 自己的
 * {@link YamlPropertySourceLoader}，与运行时同一个解析器）。</p>
 */
class GatewayWhitelistParityTest {

    /** Nacos 那份（相对模块目录）。用 Files 判断存在性：只检出单模块时跳过而不是失败。 */
    private static final Path NACOS_YAML = Path.of("..", "docker", "nacos", "gateway-service.yaml");

    @Test
    @DisplayName("application.yaml 与 docker/nacos/gateway-service.yaml 的 tj.auth.exclude-path 逐条一致")
    void excludePathMustBeIdentical() throws IOException {
        assumeTrue(Files.exists(NACOS_YAML),
                "找不到 " + NACOS_YAML.toAbsolutePath() + "（可能只检出了单个模块），跳过一致性检查");

        List<String> local = excludePathOf(new ClassPathResource("application.yaml"));
        List<String> nacos = excludePathOf(new FileSystemResource(NACOS_YAML));

        // 一致性对比：顺序也一起比 —— 顺序不同虽然语义相同，但会让"人工 diff 两份文件"变难，
        // 而人工 diff 正是目前发现这类漂移的唯一手段。
        assertThat(local).as("本地 application.yaml 的 exclude-path").isEqualTo(nacos);

        // 反向保护：把下面这几条"必须公开"的路径钉死，防止有人"精简"白名单时又漏掉它们。
        // 注册、验证码登录、找回密码、渠道回调都发生在"还没有 token"的时候。
        assertThat(local).contains(
                "/auth/v2/accounts/login",
                "/auth/v2/accounts/wx/login",
                "/user/v2/users/verify-code",
                "/user/v2/users/checkCellphone",
                "/user/v2/students/register",
                "/user/v2/students/password",
                "/pay/notify/**",
                "/pay/v2/notify/**");
    }

    /** 用运行时同一个 YAML 解析器 + Binder 把白名单读出来（顺带验证语法） */
    private static List<String> excludePathOf(Resource resource) throws IOException {
        List<PropertySource<?>> loaded =
                new YamlPropertySourceLoader().load(resource.getFilename(), resource);
        MutablePropertySources sources = new MutablePropertySources();
        loaded.forEach(sources::addLast);
        return new Binder(ConfigurationPropertySources.from(sources))
                .bind("tj.auth.exclude-path", Bindable.listOf(String.class))
                .orElse(List.of());
    }
}
