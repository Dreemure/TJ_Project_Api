package com.tjxt.tjgateway.Auth;

import com.tjxt.tjgateway.Config.AuthProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * JWKS 公钥解析测试：多把公钥（轮换过渡）与老格式兼容。
 */
class JwksPublicKeyProviderTest {

    private final JwksPublicKeyProvider provider =
            new JwksPublicKeyProvider(new AuthProperties(), null, null);

    @Test
    @DisplayName("标准 JWK Set：解析出全部公钥（当前 + 上一把）")
    void parseAllKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair current = generator.generateKeyPair();
        KeyPair previous = generator.generateKeyPair();

        String body = "{\"keys\":[" + jwk((RSAPublicKey) current.getPublic()) + ","
                + jwk((RSAPublicKey) previous.getPublic()) + "]}";

        List<RSAPublicKey> keys = provider.parsePublicKeys(body);

        assertEquals(2, keys.size());
        assertEquals(((RSAPublicKey) current.getPublic()).getModulus(), keys.get(0).getModulus());
        assertEquals(((RSAPublicKey) previous.getPublic()).getModulus(), keys.get(1).getModulus());
    }

    @Test
    @DisplayName("老格式：Base64(X.509) 返回单把公钥")
    void parseLegacySingleKey() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair pair = generator.generateKeyPair();

        List<RSAPublicKey> keys = provider.parsePublicKeys(
                Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));

        assertEquals(1, keys.size());
        assertEquals(((RSAPublicKey) pair.getPublic()).getModulus(), keys.getFirst().getModulus());
    }

    @Test
    @DisplayName("JWK 全部缺 n/e 时抛错，避免静默禁用验签")
    void rejectMalformedJwk() {
        assertThrows(IllegalStateException.class,
                () -> provider.parsePublicKeys("{\"keys\":[{\"kty\":\"RSA\"}]}"));
    }

    private String jwk(RSAPublicKey key) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return "{\"kty\":\"RSA\",\"use\":\"sig\",\"alg\":\"RS256\","
                + "\"n\":\"" + encoder.encodeToString(unsigned(key.getModulus().toByteArray())) + "\","
                + "\"e\":\"" + encoder.encodeToString(unsigned(key.getPublicExponent().toByteArray())) + "\"}";
    }

    private byte[] unsigned(byte[] bytes) {
        return bytes.length > 1 && bytes[0] == 0
                ? Arrays.copyOfRange(bytes, 1, bytes.length)
                : bytes;
    }
}
