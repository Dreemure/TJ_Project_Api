package com.tjxt.tjcourse;

import org.mybatis.spring.annotation.MapperScan;
import lombok.extern.slf4j.Slf4j;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.ConfigurableApplicationContext;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.core.env.Environment;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.scheduling.annotation.EnableScheduling;

import org.mybatis.spring.annotation.MapperScan;
import java.net.InetAddress;
import org.mybatis.spring.annotation.MapperScan;
import java.net.UnknownHostException;
import org.mybatis.spring.annotation.MapperScan;
import java.util.ArrayList;
import org.mybatis.spring.annotation.MapperScan;
import java.util.List;

@Slf4j
@EnableScheduling
@EnableAspectJAutoProxy
@MapperScan("com.tjxt.tjcourse.Mapper")
@SpringBootApplication
@EnableDiscoveryClient
public class CourseApplication {

    private static final String SEPARATOR = "-".repeat(88);

    public static void main(String[] args) throws UnknownHostException {
        ConfigurableApplicationContext ctx = SpringApplication.run(CourseApplication.class, args);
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
