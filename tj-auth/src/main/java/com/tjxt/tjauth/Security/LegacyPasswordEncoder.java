package com.tjxt.tjauth.Security;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 兼容历史密码数据的委托式密码编码器。
 *
 * <p>新数据统一由 {@code PasswordEncoderFactories} 输出 {@code {bcrypt}} 前缀；
 * 历史数据是 tj-user 用裸 {@link BCryptPasswordEncoder} 写入的、不带前缀的 bcrypt。
 * DelegatingPasswordEncoder 对没有 {@code {id}} 前缀的密文会抛异常，所以这里在委托失败时
 * 回退到裸 bcrypt 匹配，其余未知前缀同样回退，避免历史账号无法登录。</p>
 */
public final class LegacyPasswordEncoder implements PasswordEncoder {

    private static final String PREFIX_START = "{";
    private static final char PREFIX_END = '}';

    private final PasswordEncoder delegate;
    private final PasswordEncoder bcrypt = new BCryptPasswordEncoder();

    public LegacyPasswordEncoder() {
        this(PasswordEncoderFactories.createDelegatingPasswordEncoder());
    }

    /** 供测试替换委托实现。 */
    LegacyPasswordEncoder(PasswordEncoder delegate) {
        this.delegate = delegate;
    }

    @Override
    public String encode(CharSequence rawPassword) {
        return delegate.encode(rawPassword);
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (rawPassword == null || encodedPassword == null || encodedPassword.isEmpty()) {
            return false;
        }
        if (!encodedPassword.startsWith(PREFIX_START)) {
            // 历史数据：裸 bcrypt
            return bcryptMatches(rawPassword, encodedPassword);
        }
        try {
            return delegate.matches(rawPassword, encodedPassword);
        } catch (RuntimeException e) {
            // 未注册的 {id}（或密文损坏）：按裸 bcrypt 再试一次
            return bcryptMatches(rawPassword, stripId(encodedPassword));
        }
    }

    @Override
    public boolean upgradeEncoding(String encodedPassword) {
        if (encodedPassword == null || encodedPassword.isEmpty()) {
            return false;
        }
        if (!encodedPassword.startsWith(PREFIX_START)) {
            // 裸 bcrypt 需要升级成带 {bcrypt} 前缀的格式；实际落库由 user 服务负责
            return true;
        }
        try {
            return delegate.upgradeEncoding(encodedPassword);
        } catch (RuntimeException e) {
            return true;
        }
    }

    private boolean bcryptMatches(CharSequence rawPassword, String encodedPassword) {
        try {
            return bcrypt.matches(rawPassword, encodedPassword);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** 去掉 {@code {id}} 前缀，只留密文。 */
    private String stripId(String encodedPassword) {
        int end = encodedPassword.indexOf(PREFIX_END);
        return end < 0 ? encodedPassword : encodedPassword.substring(end + 1);
    }
}
