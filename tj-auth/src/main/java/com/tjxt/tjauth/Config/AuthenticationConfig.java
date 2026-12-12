package com.tjxt.tjauth.Config;

import com.tjxt.tjauth.Security.LegacyPasswordEncoder;
import com.tjxt.tjauth.Security.TjDaoAuthenticationProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationEventPublisher;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DefaultAuthenticationEventPublisher;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authentication.event.AuthenticationFailureServiceExceptionEvent;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Map;

/**
 * 登录认证的 Spring Security 装配。
 *
 * <p>登录失败锁定的 Redis 计数仍在 {@code LoginAttemptGuard}，这里只负责凭据校验、
 * 密码编码兼容与认证事件发布。</p>
 */
@Configuration(proxyBeanMethods = false)
public class AuthenticationConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new LegacyPasswordEncoder();
    }

    @Bean
    public DaoAuthenticationProvider daoAuthenticationProvider(UserDetailsService userDetailsService,
                                                               PasswordEncoder passwordEncoder) {
        return new TjDaoAuthenticationProvider(userDetailsService, passwordEncoder);
    }

    @Bean
    public AuthenticationEventPublisher authenticationEventPublisher(ApplicationEventPublisher eventPublisher) {
        DefaultAuthenticationEventPublisher publisher = new DefaultAuthenticationEventPublisher(eventPublisher);
        // ProviderManager 按异常类型及其父类查事件映射：UserDetailsService（含 gRPC 调用）抛出的异常会被
        // DaoAuthenticationProvider 包成 InternalAuthenticationServiceException，默认没有对应事件，
        // 失败会被静默丢弃。这里补上映射，保证 login_failed 仍只由 AuthenticationEventListener 输出。
        publisher.setAdditionalExceptionMappings(Map.of(
                InternalAuthenticationServiceException.class, AuthenticationFailureServiceExceptionEvent.class));
        return publisher;
    }

    @Bean
    public AuthenticationManager authenticationManager(DaoAuthenticationProvider daoAuthenticationProvider,
                                                       AuthenticationEventPublisher authenticationEventPublisher) {
        ProviderManager providerManager = new ProviderManager(daoAuthenticationProvider);
        providerManager.setAuthenticationEventPublisher(authenticationEventPublisher);
        return providerManager;
    }
}
