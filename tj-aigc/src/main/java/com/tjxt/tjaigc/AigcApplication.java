package com.tjxt.tjaigc;

import com.tjxt.tjaigc.Config.AiProperties;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * 学习助手服务启动入口。
 */
@SpringBootApplication(
        excludeName = "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")
@EnableConfigurationProperties(AiProperties.class)
public class AigcApplication {
    public static void main(String[] args) {
        SpringApplication.run(AigcApplication.class, args);
    }
}
