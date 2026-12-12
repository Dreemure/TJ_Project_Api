package com.tjxt.tjuser.Config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 用户密码编码配置。
 *
 * <p>新密码统一以 {@code {bcrypt}} 前缀写入（DelegatingPasswordEncoder 的默认格式），
 * 便于后续更换编码算法；历史数据是裸 {@code $2a$} 哈希，匹配不到编码器 id 时回退为
 * BCrypt 校验。</p>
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
        DelegatingPasswordEncoder encoder =
                (DelegatingPasswordEncoder) PasswordEncoderFactories.createDelegatingPasswordEncoder();
        // 历史密码没有 {bcrypt} 前缀，未指定编码器 id 时按裸 BCrypt 校验
        encoder.setDefaultPasswordEncoderForMatches(new BCryptPasswordEncoder());
        return encoder;
        // 原实现：return new BCryptPasswordEncoder();（只写裸哈希，无法区分编码算法）
    }
}
