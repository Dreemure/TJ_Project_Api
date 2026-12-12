package com.tjxt.tjauth.Utils;

import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.exceptions.TokenExpiredException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Constants.AuthConstants;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * JWT 签发与校验器（RS256）。
 * 职责：
 *   1. 用私钥签发 access token / refresh token
 *   2. 用公钥校验 refresh token
 *   3. 把 refresh token 的 JTI 存 Redis（用于登出、单点控制）
 * 说明：与 AuthUtils 互补——本类签发 + 校验 refresh，AuthUtils 校验 access。
 *
 * @author Dream
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtIssuer {

    private final AuthProperties authProperties;
    private final RsaKeyLoader rsaKeyLoader;
    private final StringRedisTemplate stringRedisTemplate;

    private Algorithm algorithm;
    private JWTVerifier verifier;
    private JWTVerifier previousVerifier;
    private String keyId;

    /**
     * 初始化JWT签发器。
     */
    @PostConstruct
    public void init() {
        // 加载私钥 + 公钥（签发用私钥，校验用公钥）
        PrivateKey privateKey = rsaKeyLoader.loadPrivateKey(
                authProperties.getJwt().getPrivateKeyPath());
        PublicKey publicKey = rsaKeyLoader.loadPublicKey(
                authProperties.getJwt().getPublicKeyPath());

        verifyKeyPair(privateKey, publicKey);

        this.algorithm = Algorithm.RSA256((RSAPublicKey) publicKey, (RSAPrivateKey) privateKey);
        this.keyId = JwtKeyId.of(publicKey);
        this.verifier = JWT.require(algorithm)
                .withIssuer(authProperties.getJwt().getIssuer())
                .build();
        // 轮换过渡期：加载上一把公钥，旧 refresh token 仍可验签
        String previousPublicKeyPath = authProperties.getJwt().getPreviousPublicKeyPath();
        if (StringUtils.hasText(previousPublicKeyPath)) {
            PublicKey previousPublicKey = rsaKeyLoader.loadPublicKey(previousPublicKeyPath);
            this.previousVerifier = JWT.require(
                            Algorithm.RSA256((RSAPublicKey) previousPublicKey, null))
                    .withIssuer(authProperties.getJwt().getIssuer())
                    .build();
            log.info("已加载上一把 JWT 公钥（轮换过渡），指纹：{}",
                    fingerprint(previousPublicKey));
        }
        log.info("JWT 签发器初始化完成，算法：RS256，公钥指纹：{}",
                fingerprint(publicKey));
    }

    /** 启动时确认公钥和私钥确实是一对，避免配置写错后运行到登录才暴露问题。 */
    private void verifyKeyPair(PrivateKey privateKey, PublicKey publicKey) {
        try {
            byte[] challenge = "tj-auth-jwt-key-check".getBytes(StandardCharsets.UTF_8);
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign((RSAPrivateKey) privateKey);
            signature.update(challenge);
            byte[] signed = signature.sign();
            signature.initVerify((RSAPublicKey) publicKey);
            signature.update(challenge);
            if (!signature.verify(signed)) {
                throw new IllegalStateException("JWT 公钥与私钥不匹配");
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("JWT 公钥与私钥校验失败", e);
        }
    }

    /** 只记录公钥指纹前 16 个十六进制字符，便于核对且不暴露密钥内容。 */
    private String fingerprint(PublicKey publicKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(publicKey.getEncoded());
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (Exception e) {
            return "unknown";
        }
    }

    // ==================== 签发 ====================

    /**
     * 签发 access token。
     *
     * @param user 登录用户信息（含 userId / roleId / roleName）
     * @param loginScope 登录端类型；管理端为 admin
     * @param sessionId Web 服务端会话 ID
     * @param jkt 令牌绑定的客户端公钥指纹（DPoP cnf.jkt）；为 {@code null} 时不写 cnf 声明
     * @return JWT 字符串
     */
    public String issueToken(LoginUserDTO user, String loginScope, String sessionId, String jkt) {
        // 到期时间
        Date expiresAt = new Date(System.currentTimeMillis() // 现在时间 +  authProperties配置的token生效时间
                + authProperties.getJwt().getTokenTtl().toMillis()); // 把配置里的时间转换为实际的分钟
        var builder = JWT.create()
                .withKeyId(keyId)
                .withIssuer(authProperties.getJwt().getIssuer()) // 签发者
                .withClaim(AuthConstants.CLAIM_USER_ID, user.getUserId())
                .withClaim(AuthConstants.CLAIM_ROLE_ID, user.getRoleId())
                .withClaim(AuthConstants.CLAIM_ROLE_NAME, user.getRoleName())
                // 用户类型（1-员工 2-学员 3-老师）：网关与下游 SDK 据此映射 ROLE_xxx 权限
                .withClaim(AuthConstants.CLAIM_TYPE, user.getType())
                .withClaim(AuthConstants.CLAIM_TOKEN_TYPE, AuthConstants.TOKEN_TYPE_ACCESS)
                .withClaim(AuthConstants.CLAIM_LOGIN_SCOPE, loginScope)
                .withClaim(AuthConstants.CLAIM_AUTHENTICATED_AT, user.getAuthenticatedAt())
                .withExpiresAt(expiresAt)
                .withIssuedAt(new Date());
        if (StringUtils.hasText(sessionId)) {
            builder.withClaim(AuthConstants.CLAIM_SESSION_ID, sessionId);
        }
        // 令牌绑定：没有 jkt 时不写 cnf（小程序 / 本地关闭 DPoP 的场景）
        if (StringUtils.hasText(jkt)) {
            builder.withClaim(AuthConstants.CLAIM_CNF, Map.of("jkt", jkt));
        }
        // 权限码：角色-权限表派生，供网关/SDK 做方法级鉴权
        if (user.getPermissions() != null && !user.getPermissions().isEmpty()) {
            builder.withClaim(AuthConstants.CLAIM_PERMISSIONS, user.getPermissions());
        }
        return builder.sign(algorithm);
    }

    /**
     * 签发 refresh token，同时把 JTI(UUID) 存 Redis（用于登出、单点控制）。
     *
     * @param user 登录用户信息（含 userId）
     * @param loginScope 登录端类型
     * @param sessionId Web 服务端会话 ID
     * @param jkt 令牌绑定的客户端公钥指纹（DPoP cnf.jkt）；为 {@code null} 时不绑定
     * @return JWT 字符串
     */
    public String issueRefreshToken(LoginUserDTO user, String loginScope, String sessionId, String jkt) {
        Date expiresAt = new Date(System.currentTimeMillis()
                + authProperties.getJwt().getRefreshTtl().toMillis());
        String jti = UUID.randomUUID().toString();

        var builder = JWT.create()
                .withKeyId(keyId)
                .withIssuer(authProperties.getJwt().getIssuer())
                .withJWTId(jti)
                .withClaim(AuthConstants.CLAIM_USER_ID, user.getUserId())
                .withClaim(AuthConstants.CLAIM_ROLE_ID, user.getRoleId())
                .withClaim(AuthConstants.CLAIM_ROLE_NAME, user.getRoleName())
                .withClaim(AuthConstants.CLAIM_TYPE, user.getType())
                // 标记 token 类型：刷新接口用它区分 access / refresh，避免 refresh token 被当成 access 使用
                .withClaim(AuthConstants.CLAIM_TOKEN_TYPE, AuthConstants.TOKEN_TYPE_REFRESH)
                .withClaim(AuthConstants.CLAIM_LOGIN_SCOPE, loginScope)
                .withClaim(AuthConstants.CLAIM_AUTHENTICATED_AT, user.getAuthenticatedAt())
                .withClaim(AuthConstants.CLAIM_REMEMBER_ME,
                        Boolean.TRUE.equals(user.getRememberMe()))
                .withExpiresAt(expiresAt)
                .withIssuedAt(new Date());
        if (StringUtils.hasText(sessionId)) {
            builder.withClaim(AuthConstants.CLAIM_SESSION_ID, sessionId);
        }
        // 与 access token 一样带上 cnf，网关/下游据此判断该 refresh 是否绑定客户端
        if (StringUtils.hasText(jkt)) {
            builder.withClaim(AuthConstants.CLAIM_CNF, Map.of("jkt", jkt));
        }
        String token = builder.sign(algorithm);

        // 把 JTI 存入 Redis，TTL 与 token 一致
        stringRedisTemplate.opsForValue().set(
                AuthConstants.JWT_REDIS_KEY_PREFIX + jti,
                String.valueOf(user.getUserId()),
                authProperties.getJwt().getRefreshTtl().toMillis(),
                TimeUnit.MILLISECONDS);

        // 同时记录客户端公钥指纹绑定（与 jwt:uid:{jti} 并存，TTL 相同）：
        // 刷新时用它判断“这把钥匙是否就是当初登录的那把”
        if (StringUtils.hasText(jkt)) {
            stringRedisTemplate.opsForValue().set(
                    AuthConstants.JWT_DPOP_KEY_PREFIX + jti,
                    jkt,
                    authProperties.getJwt().getRefreshTtl().toMillis(),
                    TimeUnit.MILLISECONDS);
        }

        return token;
    }

    /**
     * 读取 refresh token 的客户端公钥指纹绑定。
     *
     * @param jti refresh token 的 JWT ID
     * @return 绑定的 jkt；未绑定（小程序登录 / DPoP 关闭）或记录已过期时返回 {@code null}
     */
    public String readRefreshJkt(String jti) {
        if (!StringUtils.hasText(jti)) {
            return null;
        }
        String jkt = stringRedisTemplate.opsForValue()
                .get(AuthConstants.JWT_DPOP_KEY_PREFIX + jti);
        return StringUtils.hasText(jkt) ? jkt : null;
    }

    // ==================== 校验 ====================

    /**
     * 携带续期会话标识与登录用户信息。
     */
    public record RefreshTicket(String id, LoginUserDTO user) {}

    /**
     * 验签并识别所属会话。已消费的票据仍可用于撤销这个会话。
     *
     * @param refreshToken 续期令牌
     * @return refreshticket
     */
    public RefreshTicket readRefreshTicket(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            return null;
        }
        DecodedJWT jwt = verifyRefreshSignature(refreshToken);
        if (jwt == null) {
            return null;
        }
        try {
            String type = jwt.getClaim(AuthConstants.CLAIM_TOKEN_TYPE).asString();
            if (jwt.getExpiresAt() == null || !AuthConstants.TOKEN_TYPE_REFRESH.equals(type)) {
                return null;
            }

            String jti = jwt.getId();
            Long userId = jwt.getClaim(AuthConstants.CLAIM_USER_ID).asLong();
            if (!StringUtils.hasText(jti) || userId == null) {
                return null;
            }

            var user = new LoginUserDTO();
            user.setUserId(userId);
            user.setRoleId(jwt.getClaim(AuthConstants.CLAIM_ROLE_ID).asLong());
            user.setRoleName(jwt.getClaim(AuthConstants.CLAIM_ROLE_NAME).asString());
            user.setType(readType(jwt));
            String loginScope = jwt.getClaim(AuthConstants.CLAIM_LOGIN_SCOPE).asString();
            user.setLoginScope(StringUtils.hasText(loginScope)
                    ? loginScope : AuthConstants.LOGIN_SCOPE_USER);
            user.setSessionId(jwt.getClaim(AuthConstants.CLAIM_SESSION_ID).asString());
            user.setAuthenticatedAt(authenticationTime(jwt));
            user.setRememberMe(Boolean.TRUE.equals(
                    jwt.getClaim(AuthConstants.CLAIM_REMEMBER_ME).asBoolean()));
            return new RefreshTicket(jti, user);
        } catch (JWTVerificationException e) {
            log.debug("refresh token 声明解析失败: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 校验 refresh token 的签名：优先当前公钥，失败时回退上一把（轮换过渡期）。
     * 返回 null 表示签名无效或已过期。
     */
    private DecodedJWT verifyRefreshSignature(String refreshToken) {
        try {
            return verifier.verify(refreshToken);
        } catch (TokenExpiredException e) {
            log.debug("refresh token 已过期: {}", e.getMessage());
            return null;
        } catch (JWTVerificationException e) {
            if (previousVerifier == null) {
                log.debug("refresh token 校验失败: {}", e.getMessage());
                return null;
            }
            try {
                return previousVerifier.verify(refreshToken);
            } catch (JWTVerificationException previousError) {
                log.debug("refresh token 校验失败（含上一把公钥）: {}", previousError.getMessage());
                return null;
            }
        }
    }

    /**
     * 原子消费旧 JTI。并发请求中只有一次能成功。
     *
     * @param ticket 当前续期凭证包含的会话与用户信息
     * @return Redis 中的旧令牌记录被成功删除时为 {@code true}
     */
    public boolean consumeRefreshTicket(RefreshTicket ticket) {
        if (!Boolean.TRUE.equals(stringRedisTemplate.delete(AuthConstants.JWT_REDIS_KEY_PREFIX + ticket.id()))) {
            return false;
        }
        // 记一个短期"已消费"标记：再次出现说明是重放，而不是过期后的普通失效
        stringRedisTemplate.opsForValue().set(
                AuthConstants.JWT_CONSUMED_KEY_PREFIX + ticket.id(), "1", Duration.ofSeconds(30));
        return true;
    }

    /**
     * 票据是否在最近 30 秒内被消费过（用于区分重放与过期失效）。
     *
     * @param ticket 续期票据
     * @return 最近被消费过时为 {@code true}
     */
    public boolean wasConsumedRecently(RefreshTicket ticket) {
        return Boolean.TRUE.equals(stringRedisTemplate.hasKey(
                AuthConstants.JWT_CONSUMED_KEY_PREFIX + ticket.id()));
    }

    /**
     * 缓存本轮续期签发的令牌对，供宽限期内的重复请求原样返回。
     *
     * @param jti 已消费的旧票据 ID
     * @param accessToken 新 access token
     * @param refreshToken 新 refresh token
     * @param maxAge 新 refresh Cookie 的 Max-Age（-1 表示会话 Cookie）
     */
    public void cacheRefreshResult(String jti, String accessToken, String refreshToken, int maxAge) {
        stringRedisTemplate.opsForValue().set(
                AuthConstants.JWT_REFRESH_RESULT_KEY_PREFIX + jti,
                accessToken + "|" + refreshToken + "|" + maxAge,
                Duration.ofSeconds(30));
    }

    /**
     * 读取宽限期内的续期结果。
     *
     * @param jti 已消费的旧票据 ID
     * @return 缓存的令牌对；不存在或格式异常时为 {@code null}
     */
    public RefreshResult readRefreshResult(String jti) {
        String value = stringRedisTemplate.opsForValue().get(AuthConstants.JWT_REFRESH_RESULT_KEY_PREFIX + jti);
        if (value == null) {
            return null;
        }
        String[] parts = value.split("\\|", 3);
        try {
            return parts.length == 3 ? new RefreshResult(parts[0], parts[1], Integer.parseInt(parts[2])) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 宽限期内缓存的续期结果（access token、refresh token、Cookie Max-Age）。 */
    public record RefreshResult(String accessToken, String refreshToken, int maxAge) {
    }

    /**
     * 校验令牌中的认证时间是否晚于账号的全量会话撤销时间。
     *
     * @param user 从令牌解析出的用户 ID 和认证时间
     * @return 用户及认证时间有效，且账号未全量撤销或认证晚于撤销时为 {@code true}
     */
    public boolean isAccountSessionCurrent(LoginUserDTO user) {
        if (user.getUserId() == null || user.getAuthenticatedAt() == null) {
            return false;
        }
        String revokedAt = stringRedisTemplate.opsForValue().get(
                com.tjxt.tjcommon.Constants.AuthConstants.ACCOUNT_SESSIONS_REVOKED_AT + user.getUserId());
        return revokedAt == null || user.getAuthenticatedAt() > Long.parseLong(revokedAt);
    }

    static Long authenticationTime(DecodedJWT jwt) {
        Long authenticatedAt = jwt.getClaim(AuthConstants.CLAIM_AUTHENTICATED_AT).asLong();
        if (authenticatedAt != null) {
            return authenticatedAt;
        }
        return jwt.getIssuedAt() == null ? null : jwt.getIssuedAt().getTime();
    }

    /**
     * 读取用户类型声明（1-员工 2-学员 3-老师）。
     * <p>声明缺失或格式非法时返回 null（仅导致下游无角色权限，不影响登录态）。
     */
    private Integer readType(DecodedJWT jwt) {
        try {
            return jwt.getClaim(AuthConstants.CLAIM_TYPE).asInt();
        } catch (Exception e) {
            log.debug("token 中 {} 声明格式非法: {}", AuthConstants.CLAIM_TYPE, e.getMessage());
            return null;
        }
    }

}
