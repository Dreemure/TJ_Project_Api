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
 * 校验本地与 Nacos 两份网关白名单一致，并验证 YAML 能被实际配置解析器读取。
 * <p>集合配置按来源优先级覆盖，不能依赖两份 YAML 自动合并。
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
                "GET:/course/v2/categorys/all",
                "GET:/search/v2/courses/portal",
                "GET:/search/v2/search/trending",
                "GET:/search/v2/recommend/best",
                "GET:/search/v2/recommend/new",
                "GET:/search/v2/recommend/free",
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
