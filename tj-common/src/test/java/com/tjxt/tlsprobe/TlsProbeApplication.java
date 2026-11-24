package com.tjxt.tlsprobe;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 集成测试用的最小应用：不连任何中间件，只开一个真实的 Tomcat。
 *
 * <p>包名故意独立成 {@code com.tjxt.tlsprobe}：组件扫描只扫这个包，
 * 不会把 tj-common 里那些需要 MySQL/Redis 的自动配置装配进来。
 */
@SpringBootApplication
public class TlsProbeApplication {

    public static void main(String[] args) {
        SpringApplication.run(TlsProbeApplication.class, args);
    }
}
