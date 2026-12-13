package com.tjxt.payservice.Config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * pay-service 的安全链。
 *
 * <p><b>为什么需要这个类</b>：pay-service 引了 {@code spring-boot-starter-security}，
 * 但没有自定义 {@code SecurityFilterChain}。Spring Boot 4 的
 * {@code ServletWebSecurityAutoConfiguration} 在检测不到 {@code SecurityFilterChain} Bean 时，
 * 会生成一条"所有请求都要认证"的默认链（formLogin + httpBasic），
 * 结果连 {@code /v2/pay-channels/list} 和支付回调都会先被拦成 401。
 * 明细与实测证据见 docs/security/spring-security-impl.md。</p>
 *
 * <p><b>为什么这里是 permitAll</b>：pay-service 不直连公网，只以 ClusterIP 形式
 * 被网关调用（网关侧已完成 JWT 校验，并只对
 * {@code /pay/v2/pay-channels} 的写操作额外收紧到员工角色）；回调接口
 * {@code /notify/**} 面向支付宝/微信，本身要靠签名校验，不能要求登录。
 * 所以"服务内再拦一遍"只会把正常流量拦死，拿不到任何额外安全性。</p>
 *
 * <p><b>边界</b>：本类是"显式放行"，不是"接入 SDK 的认证"。如果以后要在服务内做
 * 用户级鉴权（比如网关透传的 {@code user-info} 头），必须先解决"服务可被集群内
 * 任意 Pod 直接访问、伪造头无法防御"的信任边界问题，再引入方法级安全。</p>
 */
@Configuration
@EnableWebSecurity
public class PaySecurityConfig {

    @Bean
    public SecurityFilterChain payServiceSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                // 无状态 + 仅服务间调用：session、csrf、表单登录、Basic 认证都不需要
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // 身份由网关保证，服务内全部放行
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }
}
