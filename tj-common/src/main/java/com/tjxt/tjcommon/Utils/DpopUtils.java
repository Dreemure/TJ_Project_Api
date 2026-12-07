package com.tjxt.tjcommon.Utils;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.util.Base64;

/**
 * DPoP（RFC 9449）证明的纯计算工具：解析 JWT proof、用内嵌 JWK 验签、计算 JWK 指纹（jkt）与 access token 哈希（ath）。
 *
 * <p>本类**不判断请求语义**（htm/htu/iat/jti 是否与请求匹配、jti 是否重放），
 * 这些交给调用方：网关按实际请求校验，auth 按登录/刷新端点校验。</p>
 *
 * <p>协议约定：</p>
 * <ul>
 *   <li>proof 是 JWT：header = {@code {"typ":"dpop+jwt","alg":"ES256","jwk":{...}}}，payload 必带
 *       {@code htm / htu / iat / jti}，可选 {@code ath}；</li>
 *   <li>签名算法固定 ES256（ECDSA P-256 + SHA-256），签名编码为 IEEE P1363（raw r‖s，64 字节），
 *       与浏览器 Web Crypto 的 {@code subtle.sign} 原生输出一致；</li>
 *   <li>jkt = RFC 7638 JWK 指纹（SHA-256 后 Base64url）。</li>
 * </ul>
 *
 * <p>实现细节：验签复用 {@link RequestSignUtils#verifyP1363}，避免再写一份 P1363→DER 的转换。</p>
 */
public final class DpopUtils {

    /** DPoP 请求头名 */
    public static final String HEADER = "DPoP";
    /** proof 的 typ 声明值 */
    public static final String TYP = "dpop+jwt";
    /** proof 的签名算法（只接受 ES256） */
    public static final String ALG = "ES256";
    /** 支持的内嵌公钥曲线 */
    public static final String CURVE = "P-256";

    /** proof 声明：HTTP 方法 */
    public static final String CLAIM_HTM = "htm";
    /** proof 声明：HTTP 目标 URI（不含查询串） */
    public static final String CLAIM_HTU = "htu";
    /** proof 声明：签发时间（Unix 秒） */
    public static final String CLAIM_IAT = "iat";
    /** proof 声明：一次性随机 ID */
    public static final String CLAIM_JTI = "jti";
    /** proof 声明：access token 的 SHA-256（Base64url）；登录/刷新等无 token 的场景不带 */
    public static final String CLAIM_ATH = "ath";

    private static final String JWK_KTY = "kty";
    private static final String JWK_CRV = "crv";
    private static final String JWK_X = "x";
    private static final String JWK_Y = "y";

    /** P-256 坐标长度（字节） */
    private static final int P256_COORDINATE_LENGTH = 32;

    private DpopUtils() {
    }

    // ==================== 数据模型 ====================

    /** DPoP proof 里的公钥（EC P-256，坐标为 Base64url 无 padding）。 */
    public record Jwk(String kty, String crv, String x, String y) {

        /** RFC 7638 指纹（jkt） */
        public String thumbprint() {
            return DpopUtils.thumbprint(this);
        }
    }

    /** 解析并验签通过的 proof。 */
    public record Proof(Jwk jwk, String jkt, String htm, String htu, long iat, String jti, String ath) {
    }

    /** 失败原因：调用方据此决定日志/返回文案，不用解析异常文本。 */
    public enum Reason {
        /** 不是三段式 JWT、JSON 损坏、必填声明缺失 */
        MALFORMED,
        /** typ/alg 不符合要求 */
        HEADER,
        /** jwk 缺失、曲线不对、坐标长度不对 */
        JWK,
        /** 签名不匹配 */
        SIGNATURE
    }

    /** DPoP 证明不可用。 */
    public static class DpopException extends RuntimeException {
        private final Reason reason;

        public DpopException(Reason reason, String message) {
            super(message);
            this.reason = reason;
        }

        public Reason getReason() {
            return reason;
        }
    }

    // ==================== 解析与验签 ====================

    /**
     * 解析 proof 并校验签名。
     *
     * <p>只做“结构与签名”校验；htm / htu / iat / jti / ath 的语义检查由调用方完成
     * （调用方还要做 jti 重放检测）。</p>
     *
     * @param proofJwt DPoP 头里的 JWT 字符串
     * @return 解析后的 proof
     * @throws DpopException 格式/头/公钥/签名任一不通过
     */
    public static Proof parseAndVerify(String proofJwt) {
        if (proofJwt == null || proofJwt.isBlank()) {
            throw new DpopException(Reason.MALFORMED, "缺少 DPoP 证明");
        }
        String[] parts = proofJwt.split("\\.", -1);
        if (parts.length != 3) {
            throw new DpopException(Reason.MALFORMED, "DPoP 证明不是三段式 JWT");
        }

        byte[] headerBytes;
        byte[] payloadBytes;
        byte[] signatureBytes;
        try {
            headerBytes = base64UrlDecode(parts[0]);
            payloadBytes = base64UrlDecode(parts[1]);
            signatureBytes = base64UrlDecode(parts[2]);
        } catch (IllegalArgumentException e) {
            throw new DpopException(Reason.MALFORMED, "DPoP 证明不是合法的 Base64url");
        }

        JSONObject header = parseJson(headerBytes);
        if (!TYP.equals(header.getString("typ"))) {
            throw new DpopException(Reason.HEADER, "DPoP 证明 typ 必须是 dpop+jwt");
        }
        if (!ALG.equals(header.getString("alg"))) {
            throw new DpopException(Reason.HEADER, "DPoP 证明只接受 ES256");
        }

        Jwk jwk = parseJwk(header.getJSONObject("jwk"));

        // 签名输入是 "header.payload" 两段原文（Base64url 串），不是解码后的字节。
        // ES256 的签名在 JWT 里就是 P1363（raw r‖s），可直接交给 verifyP1363。
        String signingInput = parts[0] + "." + parts[1];
        if (!RequestSignUtils.verifyP1363(toPublicKey(jwk), signingInput, signatureBytes)) {
            throw new DpopException(Reason.SIGNATURE, "DPoP 证明签名不匹配");
        }

        JSONObject payload = parseJson(payloadBytes);
        String htm = payload.getString(CLAIM_HTM);
        String htu = payload.getString(CLAIM_HTU);
        String jti = payload.getString(CLAIM_JTI);
        Long iat = payload.getLong(CLAIM_IAT);
        if (htm == null || htm.isBlank() || htu == null || htu.isBlank()
                || jti == null || jti.isBlank() || iat == null) {
            throw new DpopException(Reason.MALFORMED, "DPoP 证明缺少 htm/htu/iat/jti");
        }

        return new Proof(jwk, thumbprint(jwk), htm, htu, iat, jti, payload.getString(CLAIM_ATH));
    }

    /**
     * 解析并校验 JWK：必须是 EC P-256，x/y 为 32 字节 Base64url。
     */
    public static Jwk parseJwk(JSONObject jwkJson) {
        if (jwkJson == null) {
            throw new DpopException(Reason.JWK, "DPoP 证明缺少 jwk");
        }
        String kty = jwkJson.getString(JWK_KTY);
        String crv = jwkJson.getString(JWK_CRV);
        String x = jwkJson.getString(JWK_X);
        String y = jwkJson.getString(JWK_Y);
        if (!"EC".equals(kty)) {
            throw new DpopException(Reason.JWK, "DPoP 公钥 kty 必须是 EC");
        }
        if (!CURVE.equals(crv)) {
            throw new DpopException(Reason.JWK, "DPoP 公钥曲线必须是 P-256");
        }
        if (x == null || y == null || base64UrlDecode(x).length != P256_COORDINATE_LENGTH
                || base64UrlDecode(y).length != P256_COORDINATE_LENGTH) {
            throw new DpopException(Reason.JWK, "DPoP 公钥坐标必须是 32 字节 Base64url");
        }
        return new Jwk(kty, crv, x, y);
    }

    // ==================== 公钥与指纹 ====================

    /**
     * JWK → JDK 公钥（EC P-256）。
     */
    public static PublicKey toPublicKey(Jwk jwk) {
        try {
            AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec("secp256r1"));
            ECParameterSpec spec = parameters.getParameterSpec(ECParameterSpec.class);

            ECPoint point = new ECPoint(
                    new BigInteger(1, base64UrlDecode(jwk.x())),
                    new BigInteger(1, base64UrlDecode(jwk.y())));
            return KeyFactory.getInstance("EC")
                    .generatePublic(new ECPublicKeySpec(point, spec));
        } catch (Exception e) {
            throw new DpopException(Reason.JWK, "DPoP 公钥无法解析为 EC P-256");
        }
    }

    /**
     * RFC 7638 指纹：按成员名字典序取 {@code crv/kty/x/y}，无空白拼接后 SHA-256，再 Base64url。
     *
     * <p>⚠️ 顺序固定为 crv → kty → x → y（与 RFC 示例一致），不能按插入顺序；
     * 改动这里会让服务端算出的 jkt 与客户端/其他实现不一致。</p>
     */
    public static String thumbprint(Jwk jwk) {
        String canonical = "{\"crv\":\"" + jwk.crv() + "\",\"kty\":\"" + jwk.kty()
                + "\",\"x\":\"" + jwk.x() + "\",\"y\":\"" + jwk.y() + "\"}";
        return base64Url(sha256(canonical.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * ath = Base64url(SHA-256(ASCII(access token)))，按 RFC 9449 定义。
     */
    public static String ath(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            throw new DpopException(Reason.MALFORMED, "计算 ath 时 access token 为空");
        }
        return base64Url(sha256(accessToken.getBytes(StandardCharsets.US_ASCII)));
    }

    // ==================== 编解码 ====================

    /** 字节数组 → Base64url（无 padding） */
    public static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Base64url → 字节数组 */
    public static byte[] base64UrlDecode(String value) {
        return Base64.getUrlDecoder().decode(value);
    }

    private static byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static JSONObject parseJson(byte[] bytes) {
        try {
            JSONObject object = JSON.parseObject(new String(bytes, StandardCharsets.UTF_8));
            if (object == null) {
                throw new DpopException(Reason.MALFORMED, "DPoP 证明 JSON 为空");
            }
            return object;
        } catch (DpopException e) {
            throw e;
        } catch (Exception e) {
            throw new DpopException(Reason.MALFORMED, "DPoP 证明 JSON 解析失败");
        }
    }
}
