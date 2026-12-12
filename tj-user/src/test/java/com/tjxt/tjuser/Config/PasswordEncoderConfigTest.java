package com.tjxt.tjuser.Config;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 校验密码编码器写入格式与历史裸 BCrypt 数据的兼容性。
 */
class PasswordEncoderConfigTest {

    private static PasswordEncoder passwordEncoder;

    @BeforeAll
    static void setUp() {
        passwordEncoder = new UserConfig().passwordEncoder();
    }

    @Test
    void newPasswordIsWrittenWithBcryptPrefix() {
        String encoded = passwordEncoder.encode("S3cret!pass");

        assertThat(encoded).startsWith("{bcrypt}$2a$");
        assertThat(encoded).isNotEqualTo("S3cret!pass");
        assertThat(passwordEncoder.matches("S3cret!pass", encoded)).isTrue();
        assertThat(passwordEncoder.matches("wrong-password", encoded)).isFalse();
    }

    @Test
    void legacyRawBcryptHashStillMatches() {
        // 历史数据由改造前的 BCryptPasswordEncoder 写入，没有 {bcrypt} 前缀
        String legacyHash = new BCryptPasswordEncoder().encode("legacy-pass");
        assertThat(legacyHash).startsWith("$2a$").doesNotStartWith("{bcrypt}");

        assertThat(passwordEncoder.matches("legacy-pass", legacyHash)).isTrue();
        assertThat(passwordEncoder.matches("wrong-password", legacyHash)).isFalse();
    }

    @Test
    void upgradeEncodingFlagsLegacyHashesOnly() {
        String legacyHash = new BCryptPasswordEncoder().encode("same-pass");
        String newHash = passwordEncoder.encode("same-pass");

        assertThat(passwordEncoder.upgradeEncoding(legacyHash)).isTrue();
        assertThat(passwordEncoder.upgradeEncoding(newHash)).isFalse();
    }
}
