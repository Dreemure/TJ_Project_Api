package com.tjxt.tjauth.Controller;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Utils.RsaKeyLoader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * JWKS 端点测试：轮换过渡期返回当前 + 上一把公钥。
 */
class JwkControllerTest {

    @Test
    @DisplayName("配置上一把公钥后，JWKS 返回两把钥匙且 kid 不同")
    void returnsCurrentAndPreviousKeys() throws Exception {
        Path dir = Files.createTempDirectory("jwk-controller-test");
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair current = generator.generateKeyPair();
        KeyPair previous = generator.generateKeyPair();
        Path currentPem = writePublicKey(dir.resolve("current.pem"), (RSAPublicKey) current.getPublic());
        Path previousPem = writePublicKey(dir.resolve("previous.pem"), (RSAPublicKey) previous.getPublic());

        AuthProperties properties = new AuthProperties();
        properties.getJwt().setPublicKeyPath("file:" + currentPem.toAbsolutePath());
        properties.getJwt().setPreviousPublicKeyPath("file:" + previousPem.toAbsolutePath());
        JwkController controller = new JwkController(properties,
                new RsaKeyLoader(new DefaultResourceLoader(), properties));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> keys = (List<Map<String, Object>>) controller.getJwk().get("keys");

        assertEquals(2, keys.size());
        assertNotEquals(keys.get(0).get("kid"), keys.get(1).get("kid"));
    }

    private Path writePublicKey(Path path, RSAPublicKey key) throws Exception {
        String body = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(key.getEncoded());
        Files.writeString(path, "-----BEGIN PUBLIC KEY-----\n" + body + "\n-----END PUBLIC KEY-----\n");
        return path;
    }
}
