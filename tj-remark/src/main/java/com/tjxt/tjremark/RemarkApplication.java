package com.tjxt.tjremark;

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
 * 点赞服务启动类。
 *
 * <p><b>为什么这里显式声明 {@code @MapperScan}</b>：tj-common 的 {@code MybatisPlusConfig}
 * 本身不做 Mapper 扫描，剩下的就靠 MyBatis-Plus 的自动扫描；而自动扫描的行为在不同版本下有两种
 * ——只扫带 {@code @Mapper} 的接口，或扫启动类包下**全部**接口。若是后者，
 * {@code Service} 层的 {@code ILikedRecordService} 也会被注册成 Mapper 代理，
 * 与 {@code LikedRecordServiceRedisImpl} 形成同类型双 Bean，启动直接失败。
 * 显式限定到 Mapper 包后（与老项目的 {@code @MapperScan("com.tianji.remark.mapper")} 一致），
 * 两种行为下都只有 {@code LikedRecordMapper} 一个 Mapper 被注册，消除了这个不确定性。</p>
 *
 * <p><b>与老项目启动类的三处差异</b>：</p>
 * <ol>
 *   <li>老项目用 {@code SpringApplicationBuilder} 手工打印启动地址；新项目统一交给
 *       Spring Boot 自身日志，不再重复造轮子（与 tj-user 一致）。</li>
 *   <li>老项目有 {@code @EnableScheduling}（为了让 {@code LikedTimesCheckTask} 上的
 *       {@code @Scheduled} 生效）。新项目的定时任务改由 PowerJob 控制台触发
 *       （见 {@code Processor/LikedTimesCheckJob}），不需要 Spring 的调度器，
 *       因此**故意不加** {@code @EnableScheduling}：加了反而会让人以为还有本地定时任务。</li>
 *   <li>老项目是 Nacos bootstrap 配置（bootstrap.yml + spring-cloud-starter-bootstrap）；
 *       新项目用 {@code spring.config.import} 显式导入 Nacos 配置（见 application.yaml），
 *       启动类不需要任何相关注解。</li>
 * </ol>
 */
@Slf4j
@MapperScan("com.tjxt.tjremark.Mapper")
@SpringBootApplication
public class RemarkApplication {

    private static final String SEPARATOR = "-".repeat(88);

    public static void main(String[] args) {
        ConfigurableApplicationContext ctx = SpringApplication.run(RemarkApplication.class, args);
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
