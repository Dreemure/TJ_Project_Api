package com.tjxt.tjauth.Utils;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjcommon.Exceptions.UnauthorizedException;
import com.tjxt.tjcommon.Utils.DpopUtils;
import com.tjxt.tjcommon.Utils.RequestSignUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * DpopProofService 单元测试：不依赖真实 Redis，用 Mockito 模拟 StringRedisTemplate。
 */
class DpopProofServiceTest {

    private static final Base64.Encoder B64URL = Base64.getUrlEncoder().withoutPadding();

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private AuthProperties authProperties;
    private DpopProofService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.setIfAbsent(anyString(), anyString(), anyLong(), eq(TimeUnit.SECONDS)))
                .thenReturn(true);

        authProperties = new AuthProperties();
        authProperties.getDpop().setRequired(true);
        authProperties.getDpop().setWindowSeconds(300);

        service = new DpopProofService(redisTemplate, authProperties);
    }

    @Test
    void validProofReturnsJkt() throws Exception {
        KeyPair keyPair = newKeyPair();
        String jti = UUID.randomUUID().toString();
        String proof = buildProof(keyPair, proofPayload("POST", "/auth/v2/accounts/login",
                Instant.now().getEpochSecond(), jti));

        String jkt = service.verify(proof, "POST", "/v2/accounts/login");

        assertEquals(DpopUtils.parseAndVerify(proof).jkt(), jkt);
        verify(valueOperations).setIfAbsent(eq("dpop:jti:" + jkt + ":" + jti), eq("1"),
                eq(300L), eq(TimeUnit.SECONDS));
    }

    @Test
    void absoluteHtuWithGatewayPrefixIsAccepted() throws Exception {
        KeyPair keyPair = newKeyPair();
        String proof = buildProof(keyPair, proofPayload("POST",
                "https://api.example.com/auth/v2/accounts/admin/login",
                Instant.now().getEpochSecond(), UUID.randomUUID().toString()));

        String jkt = service.verify(proof, "POST", "/v2/accounts/admin/login");

        assertEquals(DpopUtils.parseAndVerify(proof).jkt(), jkt);
    }

    @Test
    void expiredIatIsRejected() throws Exception {
        KeyPair keyPair = newKeyPair();
        long staleIat = Instant.now().getEpochSecond() - 301;
        String proof = buildProof(keyPair, proofPayload("POST", "/v2/accounts/login",
                staleIat, UUID.randomUUID().toString()));

        UnauthorizedException ex = assertThrows(UnauthorizedException.class,
                () -> service.verify(proof, "POST", "/v2/accounts/login"));
        assertTrue(ex.getMessage().contains("已过期"), ex.getMessage());
    }

    @Test
    void htuMismatchIsRejected() throws Exception {
        KeyPair keyPair = newKeyPair();
        String proof = buildProof(keyPair, proofPayload("POST", "/v2/accounts/refresh",
                Instant.now().getEpochSecond(), UUID.randomUUID().toString()));

        UnauthorizedException ex = assertThrows(UnauthorizedException.class,
                () -> service.verify(proof, "POST", "/v2/accounts/login"));
        assertTrue(ex.getMessage().contains("请求地址不匹配"), ex.getMessage());
    }

    @Test
    void htmMismatchIsRejected() throws Exception {
        KeyPair keyPair = newKeyPair();
        String proof = buildProof(keyPair, proofPayload("GET", "/v2/accounts/login",
                Instant.now().getEpochSecond(), UUID.randomUUID().toString()));

        UnauthorizedException ex = assertThrows(UnauthorizedException.class,
                () -> service.verify(proof, "POST", "/v2/accounts/login"));
        assertTrue(ex.getMessage().contains("请求方法不匹配"), ex.getMessage());
    }

    @Test
    void replayedJtiIsRejected() throws Exception {
        when(valueOperations.setIfAbsent(anyString(), anyString(), anyLong(), eq(TimeUnit.SECONDS)))
                .thenReturn(false);
        KeyPair keyPair = newKeyPair();
        String proof = buildProof(keyPair, proofPayload("POST", "/v2/accounts/login",
                Instant.now().getEpochSecond(), UUID.randomUUID().toString()));

        UnauthorizedException ex = assertThrows(UnauthorizedException.class,
                () -> service.verify(proof, "POST", "/v2/accounts/login"));
        assertTrue(ex.getMessage().contains("重放"), ex.getMessage());
    }

    @Test
    void tamperedProofIsRejected() throws Exception {
        KeyPair keyPair = newKeyPair();
        String proof = buildProof(keyPair, proofPayload("POST", "/v2/accounts/login",
                Instant.now().getEpochSecond(), UUID.randomUUID().toString()));
        String tampered = proof.substring(0, proof.length() - 2) + "AA";

        UnauthorizedException ex = assertThrows(UnauthorizedException.class,
                () -> service.verify(tampered, "POST", "/v2/accounts/login"));
        assertTrue(ex.getMessage().contains("DPoP 证明无效"), ex.getMessage());
    }

    @Test
    void missingProofIsRejectedWhenRequired() {
        UnauthorizedException ex = assertThrows(UnauthorizedException.class,
                () -> service.verify(null, "POST", "/v2/accounts/login"));
        assertTrue(ex.getMessage().contains("缺少 DPoP 证明"), ex.getMessage());
    }

    @Test
    void missingProofIsAllowedWhenNotRequired() {
        authProperties.getDpop().setRequired(false);
        assertNull(service.verify(null, "POST", "/v2/accounts/login"));
    }

    // ---------- proof 构造 ----------

    private static KeyPair newKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    private static String buildProof(KeyPair keyPair, String payloadJson) throws Exception {
        ECPublicKey publicKey = (ECPublicKey) keyPair.getPublic();
        String headerJson = "{\"typ\":\"dpop+jwt\",\"alg\":\"ES256\",\"jwk\":{"
                + "\"kty\":\"EC\",\"crv\":\"P-256\","
                + "\"x\":\"" + toFixedLength(publicKey.getW().getAffineX()) + "\","
                + "\"y\":\"" + toFixedLength(publicKey.getW().getAffineY()) + "\"}}";
        String signingInput = B64URL.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                + "." + B64URL.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
        byte[] p1363 = RequestSignUtils.derToP1363(signer.sign());
        return signingInput + "." + B64URL.encodeToString(p1363);
    }

    private static String proofPayload(String htm, String htu, long iat, String jti) {
        return "{\"htm\":\"" + htm + "\",\"htu\":\"" + htu + "\","
                + "\"iat\":" + iat + ",\"jti\":\"" + jti + "\"}";
    }

    private static String toFixedLength(java.math.BigInteger value) {
        byte[] raw = value.toByteArray();
        byte[] fixed = new byte[32];
        int len = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - len, fixed, 32 - len, len);
        return B64URL.encodeToString(fixed);
    }
}
