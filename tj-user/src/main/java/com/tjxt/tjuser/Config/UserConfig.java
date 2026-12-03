package com.tjxt.tjuser.Config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 用户密码编码配置，使用 BCrypt，兼容现有 $2a$ 格式的密码哈希。
 */
@Configuration
public class UserConfig {

    /**
     * 为账户密码匹配和新密码编码提供编码器。
     *
     * @return 密码编码器
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
