package com.tjxt.tjauth.Utils;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Constants.AuthConstants;
import com.tjxt.tjcommon.Exceptions.UnauthorizedException;
import com.tjxt.tjcommon.Utils.DpopUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * DPoP（RFC 9449）proof 的语义校验服务（auth 侧：登录 / 刷新端点）。
 *
 * <p>{@link DpopUtils#parseAndVerify(String)} 只负责“结构与签名”，本类在其之上补齐调用方必须做的语义检查：</p>
 * <ol>
 *   <li>{@code htm} 必须与实际请求方法一致（登录/刷新都是 POST）；</li>
 *   <li>{@code htu} 解析成路径，剥掉网关前缀 {@code /auth} 后必须与授权端点一致；</li>
 *   <li>{@code iat} 必须落在 {@code tj.auth.dpop.window-seconds}（默认 300 秒）时间窗内；</li>
 *   <li>{@code jti} 用 Redis {@code SETNX dpop:jti:{jkt}:{jti}} 原子占位防重放，TTL 与时间窗一致。</li>
 * </ol>
 *
 * <p>登录 / 刷新场景没有 access token，因此 {@code ath} 不要求；如果客户端带了也不校验。</p>
 *
 * <p>失败一律抛 {@link UnauthorizedException}（HTTP 401），消息为中文，便于前端直接展示。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DpopProofService {

    /** 网关转发到 auth 时剥掉的服务前缀：浏览器看到 /auth/v2/...，auth 收到 /v2/... */
    private static final String GATEWAY_PREFIX = "/auth";

    private final StringRedisTemplate stringRedisTemplate;
    private final AuthProperties authProperties;

    /**
     * 校验 DPoP proof 并返回客户端公钥指纹（jkt）。
     *
     * <p>未携带 proof 时：{@code tj.auth.dpop.required=true} 抛 401；为 {@code false} 时返回
     * {@code null}，表示“无绑定”（便于本地联调 / 测试）。</p>
     *
     * @param proofJwt      请求头 {@code DPoP} 里的 proof JWT，可为空
     * @param expectedMethod 期望的 HTTP 方法（登录/刷新均为 POST）
     * @param expectedPath   期望的授权端点路径（不含网关前缀 {@code /auth}），如 {@code /v2/accounts/login}
     * @return 通过校验的客户端公钥指纹 jkt；未要求 proof 且未携带时返回 {@code null}
     * @throws UnauthorizedException proof 缺失、无效、语义不匹配或重放（401）
     */
    public String verify(String proofJwt, String expectedMethod, String expectedPath) {
        if (!StringUtils.hasText(proofJwt)) {
            if (authProperties.getDpop().isRequired()) {
                throw new UnauthorizedException("缺少 DPoP 证明");
            }
            return null;
        }

        // 1. 结构与签名（纯计算，不碰 Redis）
        DpopUtils.Proof proof;
        try {
            proof = DpopUtils.parseAndVerify(proofJwt);
        } catch (DpopUtils.DpopException e) {
            log.debug("DPoP 证明解析/验签失败: reason={}, {}", e.getReason(), e.getMessage());
            throw new UnauthorizedException("DPoP 证明无效：" + e.getMessage());
        }

        // 2. htm：必须与实际请求方法一致
        if (!expectedMethod.equalsIgnoreCase(proof.htm())) {
            throw new UnauthorizedException("DPoP 证明的请求方法不匹配");
        }

        // 3. htu：解析成路径并剥掉网关前缀后再比较
        String actualPath = normalizePath(proof.htu());
        if (!expectedPath.equals(actualPath)) {
            throw new UnauthorizedException("DPoP 证明的请求地址不匹配");
        }

        // 4. iat：时间窗（允许轻微时钟漂移）
        long windowSeconds = authProperties.getDpop().getWindowSeconds();
        long now = Instant.now().getEpochSecond();
        if (Math.abs(now - proof.iat()) > windowSeconds) {
            throw new UnauthorizedException("DPoP 证明已过期或签发时间无效");
        }

        // 5. jti：Redis 原子占位防重放。便宜检查都通过后才访问 Redis，避免垃圾请求打满 Redis。
        String replayKey = AuthConstants.DPOP_JTI_KEY_PREFIX + proof.jkt() + ":" + proof.jti();
        Boolean firstUse = stringRedisTemplate.opsForValue()
                .setIfAbsent(replayKey, "1", windowSeconds, TimeUnit.SECONDS);
        if (!Boolean.TRUE.equals(firstUse)) {
            throw new UnauthorizedException("DPoP 证明已被使用，疑似重放");
        }
        return proof.jkt();
    }

    /**
     * 把 proof 的 {@code htu} 规整成 auth 服务实际收到的路径。
     *
     * <p>兼容三种写法：绝对 URL（{@code https://host/auth/v2/...}）、带查询串的路径
     * （{@code /auth/v2/...?a=1}）、纯路径（{@code /auth/v2/...}）。
     * 规整后若以 {@code /auth} 开头则剥掉该前缀，得到 {@code /v2/...}。</p>
     *
     * @param htu proof 里的 htu 声明
     * @return 规整后的路径；无法解析时返回空串（必然与期望路径不相等，从而拒绝）
     */
    static String normalizePath(String htu) {
        if (!StringUtils.hasText(htu)) {
            return "";
        }
        String path;
        if (htu.startsWith("http://") || htu.startsWith("https://")) {
            try {
                // 绝对 URL：取 path 即可，query / fragment 不属于 htu 比较范围
                path = URI.create(htu).getPath();
            } catch (IllegalArgumentException e) {
                return "";
            }
        } else {
            path = htu;
            int query = path.indexOf('?');
            if (query >= 0) {
                path = path.substring(0, query);
            }
            int fragment = path.indexOf('#');
            if (fragment >= 0) {
                path = path.substring(0, fragment);
            }
        }
        if (path == null || path.isEmpty()) {
            return "";
        }
        if (path.equals(GATEWAY_PREFIX)) {
            return "/";
        }
        if (path.startsWith(GATEWAY_PREFIX + "/")) {
            path = path.substring(GATEWAY_PREFIX.length());
        }
        return path;
    }
}
