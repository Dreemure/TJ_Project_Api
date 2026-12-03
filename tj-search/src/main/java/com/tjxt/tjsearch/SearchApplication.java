package com.tjxt.tjsearch;

import lombok.extern.slf4j.Slf4j;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

/**
 * 搜索服务启动类。
 *
 * <p><b>为什么这里显式声明 {@code @MapperScan}</b>：tj-common 的 {@code MybatisPlusConfig}
 * 本身不做 Mapper 扫描，剩下靠 MyBatis-Plus 的自动扫描；而自动扫描在不同版本下有两种行为
 * ——只扫带 {@code @Mapper} 的接口，或扫启动类包下<b>全部</b>接口。若是后者，
 * {@code Service} 层的 {@code ISearchService}/{@code ICourseService}/{@code IInterestsService}
 * 也会被注册成 Mapper 代理，与 {@code *ServiceImpl} 形成同类型双 Bean，启动直接失败。
 * 显式限定到 {@code Mapper} 包后，两种行为下都只注册真正的 Mapper（与 tj-user 的写法一致）。</p>
 *
 * <p><b>注意</b>：本服务的 ES 仓储放在 {@code Repository} 包（{@code CourseRepository}），
 * <b>刻意不放进 {@code Mapper} 包</b>，否则会被 {@code @MapperScan} 当成 MyBatis 接口代理，
 * 启动即失败。</p>
 */
@Slf4j
@MapperScan("com.tjxt.tjsearch.Mapper")
@SpringBootApplication
public class SearchApplication {

    private static final String SEPARATOR = "-".repeat(88);

    /**
     * 启动搜索的 Spring Boot 应用。
     *
     * @param args 传给应用的命令行参数
     */
    public static void main(String[] args) {
        ConfigurableApplicationContext ctx = SpringApplication.run(SearchApplication.class, args);
        printStartupInfo(ctx.getEnvironment());
    }

    private static void printStartupInfo(Environment env) {
        String appName   = env.getProperty("spring.application.name", "unknown");
        String port      = env.getProperty("server.port", "8080");
        String protocol  = env.getProperty("server.ssl.key-store") != null ? "https" : "http";
        String profiles  = String.join(",", env.getActiveProfiles());
        String localUrl  = "%s://localhost:%s".formatted(protocol, port);

        List<String> lines = new ArrayList<>();
        lines.add(SEPARATOR);
        lines.add("  Application '%s' is running!".formatted(appName));
        lines.add("");
        lines.add("  Local:     " + localUrl);
        lines.add("  External:  %s://%s:%s".formatted(protocol, resolveHost(), port));
        lines.add("  Profile:   %s".formatted(profiles.isEmpty() ? "default" : profiles));
        lines.add(SEPARATOR);

        lines.forEach(log::info);
    }

    private static String resolveHost() {
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (UnknownHostException e) {
            return "unknown";
        }
    }

}
