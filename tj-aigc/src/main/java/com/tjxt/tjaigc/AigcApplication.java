package com.tjxt.tjaigc;

import com.tjxt.tjaigc.Config.AiProperties;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * 学习助手服务启动入口。
 */
@SpringBootApplication
@EnableConfigurationProperties(AiProperties.class)
public class AigcApplication {
    /**
     * 启动学习助手的 Spring Boot 应用。
     *
     * @param args 传给应用的命令行参数
     */
    public static void main(String[] args) {
        SpringApplication.run(AigcApplication.class, args);
    }
}
