package com.tjxt.payservice.webprobe;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.tomcat.autoconfigure.servlet.TomcatServletWebServerAutoConfiguration;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.error.ErrorMvcAutoConfiguration;

/**
 * 安全链运行时探针用的最小测试上下文。
 *
 * <p>为什么不用 {@code @SpringBootTest(classes = PayServiceApplication.class)}：
 * 主类带 {@code @MapperScan}，且 pay-service 的启动强依赖 MySQL/Nacos/PowerJob/gRPC
 * 与支付宝商户凭据（{@code PayConfig} 会在 Context 刷新阶段直接抛错），在测试里起不来，
 * 那样就只能"静态推断"，拿不到真实 HTTP 响应。</p>
 *
 * <p>因此这里只显式装配"起一个 Servlet 容器 + Spring MVC + Spring Security 默认自动配置"
 * 所需的那几个自动配置类，刻意<b>不</b>用 {@code @EnableAutoConfiguration}，
 * 避免 DataSource/Nacos/PowerJob/gRPC/Redis 等自动配置把上下文带崩。
 * 它只用于测试，不参与运行时扫描（包在 test 源码内，且与主类包名隔离）。</p>
 */
@SpringBootConfiguration
@ImportAutoConfiguration({
        TomcatServletWebServerAutoConfiguration.class,
        DispatcherServletAutoConfiguration.class,
        WebMvcAutoConfiguration.class,
        HttpMessageConvertersAutoConfiguration.class,
        JacksonAutoConfiguration.class,
        ValidationAutoConfiguration.class,
        ErrorMvcAutoConfiguration.class,
        // 以下四个类合起来等价于 Spring Boot 对 Spring Security 的默认自动配置：
        // SecurityProperties、装配 @EnableWebSecurity、注册 springSecurityFilterChain，并在没有
        // SecurityFilterChain Bean 时生成默认安全链（详见 PayServiceDefaultSecurityChainTest）。
        SecurityAutoConfiguration.class,
        ServletWebSecurityAutoConfiguration.class,
        UserDetailsServiceAutoConfiguration.class,
        SecurityFilterAutoConfiguration.class
})
public class PayWebProbeApplication {
}
