package com.tjxt.tjcommon.Utils;

import com.alibaba.fastjson2.JSONObject;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link DpopUtils} 的纯计算测试：构造真实 ES256 签名的 proof，验证解析、指纹、ath 与各类拒绝路径。
 * <p>不依赖 Spring 与 Redis。</p>
 */
class DpopUtilsTest {

    // ==================== 工具：生成密钥与构造 proof ====================

    private static KeyPair newKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    private static String toBase64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** ECPublicKey → JWK JSON（x/y 固定 32 字节左补零） */
    private static JSONObject jwkOf(ECPublicKey publicKey) {
        byte[] x = toFixedLength(publicKey.getW().getAffineX(), 32);
        byte[] y = toFixedLength(publicKey.getW().getAffineY(), 32);
        JSONObject jwk = new JSONObject();
        jwk.put("kty", "EC");
        jwk.put("crv", "P-256");
        jwk.put("x", toBase64Url(x));
        jwk.put("y", toBase64Url(y));
        return jwk;
    }

    private static byte[] toFixedLength(BigInteger value, int length) {
        byte[] raw = value.toByteArray();
        byte[] result = new byte[length];
        int copyLength = Math.min(raw.length, length);
        System.arraycopy(raw, raw.length - copyLength, result, length - copyLength, copyLength);
        return result;
    }

    /**
     * 构造一个 proof：header + payload 各 Base64url，用私钥对 "header.payload" 签名。
     * 签名先得到 DER（JDK 只输出 DER），再转 P1363，以匹配 JWT 的 ES256 编码。
     */
    private static String buildProof(KeyPair keyPair, JSONObject header, JSONObject payload) throws Exception {
        String headerPart = toBase64Url(JSONObject.toJSONString(header).getBytes(StandardCharsets.UTF_8));
        String payloadPart = toBase64Url(JSONObject.toJSONString(payload).getBytes(StandardCharsets.UTF_8));
        String signingInput = headerPart + "." + payloadPart;

        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
        byte[] p1363 = RequestSignUtils.derToP1363(signer.sign());
        return signingInput + "." + toBase64Url(p1363);
    }

    private static JSONObject dpopHeader(JSONObject jwk) {
        JSONObject header = new JSONObject();
        header.put("typ", "dpop+jwt");
        header.put("alg", "ES256");
        header.put("jwk", jwk);
        return header;
    }

    private static JSONObject proofPayload() {
        JSONObject payload = new JSONObject();
        payload.put("htm", "GET");
        payload.put("htu", "/course/v2/courses/1");
        payload.put("iat", 1_760_000_000L);
        payload.put("jti", "jti-001");
        payload.put("ath", DpopUtils.ath("access-token"));
        return payload;
    }

    // ==================== 正常路径 ====================

    @Test
    void parseAndVerifyReturnsAllClaims() throws Exception {
        KeyPair keyPair = newKeyPair();
        String proofJwt = buildProof(keyPair, dpopHeader(jwkOf((ECPublicKey) keyPair.getPublic())), proofPayload());

        DpopUtils.Proof proof = DpopUtils.parseAndVerify(proofJwt);

        assertEquals("GET", proof.htm());
        assertEquals("/course/v2/courses/1", proof.htu());
        assertEquals(1_760_000_000L, proof.iat());
        assertEquals("jti-001", proof.jti());
        assertEquals(DpopUtils.ath("access-token"), proof.ath());
        assertEquals("EC", proof.jwk().kty());
        assertEquals("P-256", proof.jwk().crv());
        // jkt 应为 43 字符的 Base64url（SHA-256 无 padding）
        assertEquals(43, proof.jkt().length());
        assertEquals(proof.jkt(), proof.jwk().thumbprint());
    }

    @Test
    void thumbprintIsDeterministicAndKeySpecific() throws Exception {
        KeyPair first = newKeyPair();
        KeyPair second = newKeyPair();

        DpopUtils.Jwk jwk1 = DpopUtils.parseJwk(jwkOf((ECPublicKey) first.getPublic()));
        DpopUtils.Jwk jwk2 = DpopUtils.parseJwk(jwkOf((ECPublicKey) first.getPublic()));
        DpopUtils.Jwk jwkOther = DpopUtils.parseJwk(jwkOf((ECPublicKey) second.getPublic()));

        assertEquals(DpopUtils.thumbprint(jwk1), DpopUtils.thumbprint(jwk2));
        assertNotEquals(DpopUtils.thumbprint(jwk1), DpopUtils.thumbprint(jwkOther));
    }

    @Test
    void athIsSha256OfTokenBase64url() throws Exception {
        String token = "header.payload.signature";
        String ath = DpopUtils.ath(token);
        String expected = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MessageDigest.getInstance("SHA-256")
                        .digest(token.getBytes(StandardCharsets.US_ASCII)));
        assertEquals(expected, ath);
    }

    // ==================== 拒绝路径 ====================

    @Test
    void rejectsTamperedPayload() throws Exception {
        KeyPair keyPair = newKeyPair();
        String proofJwt = buildProof(keyPair, dpopHeader(jwkOf((ECPublicKey) keyPair.getPublic())), proofPayload());
        String[] parts = proofJwt.split("\\.");
        String tamperedPayload = toBase64Url("{\"htm\":\"POST\"}".getBytes(StandardCharsets.UTF_8));

        DpopUtils.DpopException error = assertThrows(DpopUtils.DpopException.class,
                () -> DpopUtils.parseAndVerify(parts[0] + "." + tamperedPayload + "." + parts[2]));
        assertEquals(DpopUtils.Reason.SIGNATURE, error.getReason());
    }

    @Test
    void rejectsWrongTyp() throws Exception {
        KeyPair keyPair = newKeyPair();
        JSONObject header = dpopHeader(jwkOf((ECPublicKey) keyPair.getPublic()));
        header.put("typ", "JWT");
        String proofJwt = buildProof(keyPair, header, proofPayload());

        assertEquals(DpopUtils.Reason.HEADER,
                assertThrows(DpopUtils.DpopException.class, () -> DpopUtils.parseAndVerify(proofJwt)).getReason());
    }

    @Test
    void rejectsNonEs256Algorithm() throws Exception {
        KeyPair keyPair = newKeyPair();
        JSONObject header = dpopHeader(jwkOf((ECPublicKey) keyPair.getPublic()));
        header.put("alg", "RS256");
        String proofJwt = buildProof(keyPair, header, proofPayload());

        assertEquals(DpopUtils.Reason.HEADER,
                assertThrows(DpopUtils.DpopException.class, () -> DpopUtils.parseAndVerify(proofJwt)).getReason());
    }

    @Test
    void rejectsMissingRequiredClaim() throws Exception {
        KeyPair keyPair = newKeyPair();
        JSONObject payload = proofPayload();
        payload.remove("jti");
        String proofJwt = buildProof(keyPair, dpopHeader(jwkOf((ECPublicKey) keyPair.getPublic())), payload);

        assertEquals(DpopUtils.Reason.MALFORMED,
                assertThrows(DpopUtils.DpopException.class, () -> DpopUtils.parseAndVerify(proofJwt)).getReason());
    }

    @Test
    void rejectsWrongCurve() {
        JSONObject jwk = new JSONObject();
        jwk.put("kty", "EC");
        jwk.put("crv", "P-384");
        jwk.put("x", toBase64Url(new byte[48]));
        jwk.put("y", toBase64Url(new byte[48]));

        assertEquals(DpopUtils.Reason.JWK,
                assertThrows(DpopUtils.DpopException.class, () -> DpopUtils.parseJwk(jwk)).getReason());
    }

    @Test
    void rejectsShortCoordinate() {
        JSONObject jwk = new JSONObject();
        jwk.put("kty", "EC");
        jwk.put("crv", "P-256");
        jwk.put("x", toBase64Url(new byte[16]));
        jwk.put("y", toBase64Url(new byte[32]));

        assertEquals(DpopUtils.Reason.JWK,
                assertThrows(DpopUtils.DpopException.class, () -> DpopUtils.parseJwk(jwk)).getReason());
    }

    @Test
    void rejectsNonJwtInput() {
        assertEquals(DpopUtils.Reason.MALFORMED,
                assertThrows(DpopUtils.DpopException.class, () -> DpopUtils.parseAndVerify("not-a-jwt")).getReason());
        assertEquals(DpopUtils.Reason.MALFORMED,
                assertThrows(DpopUtils.DpopException.class, () -> DpopUtils.parseAndVerify(" ")).getReason());
    }
}
