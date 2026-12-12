package com.tjxt.tjauth.Utils;

import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * kid 的稳定性与区分度。
 */
class JwtKeyIdTest {

    @Test
    void sameKeyProducesSameKid() throws Exception {
        KeyPair pair = generate();
        assertThat(JwtKeyId.of(pair.getPublic())).isEqualTo(JwtKeyId.of(pair.getPublic()));
    }

    @Test
    void differentKeysProduceDifferentKid() throws Exception {
        KeyPair first = generate();
        KeyPair second = generate();
        assertThat(JwtKeyId.of(first.getPublic())).isNotEqualTo(JwtKeyId.of(second.getPublic()));
    }

    @Test
    void kidIsShortBase64Url() throws Exception {
        String kid = JwtKeyId.of(generate().getPublic());
        assertThat(kid).hasSize(22).matches("[A-Za-z0-9_-]+");
    }

    private KeyPair generate() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }
}
