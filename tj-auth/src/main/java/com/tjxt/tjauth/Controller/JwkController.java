package com.tjxt.tjauth.Controller;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Utils.JwtKeyId;
import com.tjxt.tjauth.Utils.RsaKeyLoader;
import io.swagger.v3.oas.annotations.Hidden;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import org.springframework.util.StringUtils;

import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * JWK 公钥端点。
 * 职责：暴露 RSA 公钥的标准 JWK 格式，供其他服务拉取用于 JWT 验签（RS256）。
 * 说明：
 *   - 遵循 RFC 7517（JWK）标准，返回 {keys: [...]} 结构
 *   - 其他服务可用 nimbus-jose-jwt 的 JWK.parse() 解析后构造 RSA 公钥
 *   - 生产环境可加 clientId / clientSecret 校验，防止公钥被任意拉取
 */
@Hidden  // 不在 Swagger 文档中显示
@RestController
@RequestMapping("/v2/jwks")
@RequiredArgsConstructor
public class JwkController {

    private final AuthProperties authProperties;
    private final RsaKeyLoader rsaKeyLoader;

    /**
     * 获取 RSA 公钥（JWK 格式）。
     * <p>轮换过渡期会同时返回上一把公钥，校验方按 kid 选择。
     *
     * @return {keys: [{kty: "RSA", n: "...", e: "...", alg: "RS256", use: "sig", kid: "..."}]}
     */
    @GetMapping
    public Map<String, Object> getJwk() {
        List<Map<String, Object>> keys = new ArrayList<>(2);
        keys.add(toJwk(rsaKeyLoader.loadPublicKey(authProperties.getJwt().getPublicKeyPath())));
        String previousPublicKeyPath = authProperties.getJwt().getPreviousPublicKeyPath();
        if (StringUtils.hasText(previousPublicKeyPath)) {
            keys.add(toJwk(rsaKeyLoader.loadPublicKey(previousPublicKeyPath)));
        }
        return Map.of("keys", keys);
    }

    /** 把公钥转成 JWK（Base64URL 编码，无 padding）。 */
    private Map<String, Object> toJwk(PublicKey publicKey) {
        RSAPublicKey rsa = (RSAPublicKey) publicKey;
        var encoder = Base64.getUrlEncoder().withoutPadding();
        return Map.of(
                "kty", "RSA",
                "use", "sig",
                "alg", "RS256",
                "kid", JwtKeyId.of(publicKey),
                "n", encoder.encodeToString(stripLeadingZero(rsa.getModulus().toByteArray())),
                "e", encoder.encodeToString(stripLeadingZero(rsa.getPublicExponent().toByteArray()))
        );
    }

    /**
     * 去掉 BigInteger.toByteArray() 可能产生的前导 0。
     * <p>BigInteger 转 byte[] 时，若最高位是 1（会被解析为负数），会在前面补一个 0x00。
     * <p>JWK 的 n/e 字段需要的是无符号大整数的 Base64URL 编码，所以要剥掉这个 0x00。
     */
    private byte[] stripLeadingZero(byte[] bytes) {
        if (bytes.length > 1 && bytes[0] == 0) {
            byte[] result = new byte[bytes.length - 1];
            System.arraycopy(bytes, 1, result, 0, result.length);
            return result;
        }
        return bytes;
    }
}
