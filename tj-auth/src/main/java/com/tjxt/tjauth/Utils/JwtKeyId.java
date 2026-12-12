package com.tjxt.tjauth.Utils;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.util.Base64;

/**
 * JWT / JWK 的 key id。
 *
 * <p>按 RFC 7638 的思路用公钥 DER 的 SHA-256 前 16 字节做 kid：
 * 同一把钥匙永远得到同一个 id，轮换钥匙后自动不同，令牌头部与 JWKS 用它可以精确对应。
 */
public final class JwtKeyId {

    private JwtKeyId() {
    }

    public static String of(PublicKey publicKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(publicKey.getEncoded());
            byte[] truncated = new byte[16];
            System.arraycopy(digest, 0, truncated, 0, truncated.length);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(truncated);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JDK 缺少 SHA-256", e);
        }
    }
}
