package com.tjxt.tjuser.Config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 用户服务的 Spring 配置。
 * <p>
 * 为什么要单独提供 {@link PasswordEncoder}：登录要校验密码、注册/重置密码要加密密码，
 * 而新项目里没有任何一个模块声明过 PasswordEncoder Bean（老项目声明在
 * {@code tianji/tj-user/.../config/SecurityConfig.java}），缺少它 {@code UserServiceImpl}
 * 会因为找不到可注入的 Bean 而启动失败。
 * </p>
 * <p>
 * 为什么必须是 {@link BCryptPasswordEncoder}：{@code db/schema.sql} 的 {@code tj_user.user}
 * 里现存密码都是 {@code $2a$10$...} 形式的 BCrypt 密文，换算法会让所有老数据无法登录。
 * </p>
 * <p>
 * 说明：tj-user 引了 {@code spring-boot-starter-security}，但这里只取它的加密工具，
 * 不启用 Web 安全过滤链（该服务对外只暴露 gRPC，HTTP 接口由网关统一鉴权）。
 * </p>
 */
@Configuration
public class UserConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
