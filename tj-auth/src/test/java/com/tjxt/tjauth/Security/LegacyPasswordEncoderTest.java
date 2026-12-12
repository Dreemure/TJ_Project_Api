package com.tjxt.tjauth.Security;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 新旧密码哈希兼容：裸 bcrypt（历史数据）与 {@code {bcrypt}} 前缀（新数据）都要能匹配。
 */
class LegacyPasswordEncoderTest {

    private static final String RAW_PASSWORD = "Temp#123456";

    private final PasswordEncoder encoder = new LegacyPasswordEncoder();
    private final String bareHash = new BCryptPasswordEncoder().encode(RAW_PASSWORD);
    private final String taggedHash = encoder.encode(RAW_PASSWORD);

    @Test
    void encodesWithBcryptPrefix() {
        assertTrue(taggedHash.startsWith("{bcrypt}"));
        assertTrue(encoder.matches(RAW_PASSWORD, taggedHash));
    }

    @Test
    void matchesLegacyBareBcryptHash() {
        assertFalse(bareHash.startsWith("{"));
        assertTrue(encoder.matches(RAW_PASSWORD, bareHash));
    }

    @Test
    void rejectsWrongPasswordForBothFormats() {
        assertFalse(encoder.matches("wrong-password", bareHash));
        assertFalse(encoder.matches("wrong-password", taggedHash));
    }

    @Test
    void flagsBareBcryptForUpgrade() {
        assertTrue(encoder.upgradeEncoding(bareHash));
        assertFalse(encoder.upgradeEncoding(taggedHash));
    }

    @Test
    void unknownPrefixFallsBackToBareBcrypt() {
        assertTrue(encoder.matches(RAW_PASSWORD, "{legacy}" + bareHash));
    }

    @Test
    void malformedOrEmptyHashNeverMatches() {
        assertFalse(encoder.matches(RAW_PASSWORD, null));
        assertFalse(encoder.matches(RAW_PASSWORD, ""));
        assertFalse(encoder.matches(RAW_PASSWORD, "{bcrypt}not-a-bcrypt-hash"));
    }
}
