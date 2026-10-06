package com.tjxt.tjpromotion;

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
 * 优惠促销服务启动类。
 *
 * <p><b>为什么这里显式声明 {@code @MapperScan}</b>：tj-common 的 {@code MybatisPlusConfig}
 * 本身不做 Mapper 扫描，剩下的就靠 MyBatis-Plus 的自动扫描；而自动扫描的行为在不同版本下有两种
 * ——只扫带 {@code @Mapper} 的接口，或扫启动类包下<b>全部</b>接口。若是后者，
 * {@code Service} 层的 {@code ICouponService}/{@code IUserCouponService} 等也会被注册成
 * Mapper 代理，与 {@code *ServiceImpl} 形成同类型双 Bean，启动直接失败。</p>
 *
 * <p>显式限定到 Mapper 包后，两种行为下都只有 4 个 Mapper 被注册（这与老项目的
 * {@code @MapperScan("com.tianji.promotion.mapper")} 一致），消除了这个不确定性。</p>
 *
 * <p>另外两点不需要在这里声明：
 * <ul>
 *   <li>{@code @EnableAsync}：tj-common 的 {@code VirtualThreadConfig} 已全局开启，
 *       {@code ExchangeCodeServiceImpl#asyncGenerateCode} 的 {@code @Async} 才会生效；</li>
 *   <li>gRPC 服务端：{@code PromotionGrpcService} 是个 {@code BindableService} Bean，
 *       Spring gRPC 自动绑定；端口见 {@code promotion-service.yaml} 的 {@code spring.grpc.server.port}。</li>
 * </ul>
 * </p>
 */
@Slf4j
@MapperScan("com.tjxt.tjpromotion.Mapper")
@SpringBootApplication
public class PromotionApplication {

    private static final String SEPARATOR = "-".repeat(88);

    public static void main(String[] args) {
        ConfigurableApplicationContext ctx = SpringApplication.run(PromotionApplication.class, args);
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
