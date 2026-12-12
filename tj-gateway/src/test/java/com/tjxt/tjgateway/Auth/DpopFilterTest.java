package com.tjxt.tjgateway.Auth;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.tjxt.tjcommon.Constants.AuthConstants;
import com.tjxt.tjcommon.Utils.DpopUtils;
import com.tjxt.tjgateway.Config.SignProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.math.BigInteger;
import java.net.URI;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * DpopFilter 单测：真实 ES256 签名 + MockServerWebExchange + mock 的 ReactiveStringRedisTemplate。
 * <p>覆盖全局默认生效（任意路由携带 token 均校验、无 token 匿名请求交由 Security 链、OPTIONS 放行）、
 * 各校验失败分支与通过路径的 Redis key/TTL。</p>
 */
class DpopFilterTest {

    private static final String PATH = "/course/v2/courses/1";
    private static final String OTHER_ROUTE_PATH = "/user/v2/students/me";
    private static final long WINDOW = 300L;

    private KeyPair keyPair;
    private String jkt;
    private SignProperties properties;
    private ReactiveStringRedisTemplate redis;
    private ReactiveValueOperations<String, String> valueOps;
    private DpopFilter filter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        keyPair = generator.generateKeyPair();

        redis = mock(ReactiveStringRedisTemplate.class);
        valueOps = (ReactiveValueOperations<String, String>) mock(ReactiveValueOperations.class);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(Mono.just(true));

        properties = new SignProperties();
        filter = new DpopFilter(properties, redis);

        // jkt 由公钥决定：先用一个探针 proof 让 DpopUtils 算出来，再拿它签真实令牌
        jkt = DpopUtils.parseAndVerify(
                proof("GET", PATH, "probe", Instant.now().getEpochSecond(), "probe-jti")).jkt();
    }

    @Test
    @DisplayName("校验通过：jkt 写入 exchange，Redis key=dpop:jti:{jkt}:{jti}，TTL 覆盖时间窗")
    void passesAndStoresJkt() {
        String token = accessToken(jkt);
        String jti = "jti-ok";
        String dpop = proof("GET", PATH, DpopUtils.ath(token),
                Instant.now().getEpochSecond() - 5, jti);
        var exchange = exchange(HttpMethod.GET, PATH, dpop, token);
        var chain = new RecordingChain();

        filter.filter(exchange, chain).block();

        assertThat(chain.called).isTrue();
        assertThat(exchange.getAttributes()).containsEntry(DpopFilter.DPOP_JKT_ATTRIBUTE, jkt);
        ArgumentCaptor<String> keyCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(valueOps).setIfAbsent(keyCaptor.capture(), eq("1"), ttlCaptor.capture());
        assertThat(keyCaptor.getValue()).isEqualTo("dpop:jti:" + jkt + ":" + jti);
        assertThat(ttlCaptor.getValue()).isBetween(Duration.ofSeconds(290), Duration.ofSeconds(300));
    }

    @Test
    @DisplayName("htu 可以是带 scheme/host 的完整 URL：只取 path 比较")
    void acceptsAbsoluteHtu() {
        String token = accessToken(jkt);
        String dpop = proof("GET", "https://api.example.com" + PATH, DpopUtils.ath(token),
                Instant.now().getEpochSecond(), "jti-absolute");
        var exchange = exchange(HttpMethod.GET, PATH, dpop, token);
        var chain = new RecordingChain();

        filter.filter(exchange, chain).block();

        assertThat(chain.called).isTrue();
    }

    @Test
    @DisplayName("携带访问令牌但缺少 DPoP proof：401（防止不发头降级绕过）")
    void rejectsMissingProofWhenTokenPresent() {
        var chain = new RecordingChain();
        var noProof = exchange(HttpMethod.GET, PATH, null, accessToken(jkt));
        filter.filter(noProof, chain).block();
        assertThat(noProof.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(noProof.getResponse().getBodyAsString().block())
                .contains("\"code\":401").contains("缺少 DPoP 证明");

        var noToken = exchange(HttpMethod.GET, PATH, null, null);
        filter.filter(noToken, chain).block();
        assertThat(chain.called).isTrue();
    }

    @Test
    @DisplayName("全局生效：任意业务路由带令牌都强制校验 DPoP")
    void enforcesGloballyAcrossRoutes() {
        var chain = new RecordingChain();
        var noProof = exchange(HttpMethod.GET, OTHER_ROUTE_PATH, null, accessToken(jkt));
        filter.filter(noProof, chain).block();
        assertThat(noProof.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(chain.called).isFalse();

        String token = accessToken(jkt);
        String dpop = proof("GET", OTHER_ROUTE_PATH, DpopUtils.ath(token),
                Instant.now().getEpochSecond(), "jti-other-route");
        var exchange = exchange(HttpMethod.GET, OTHER_ROUTE_PATH, dpop, token);
        filter.filter(exchange, chain).block();
        assertThat(chain.called).isTrue();
        assertThat(exchange.getAttributes()).containsEntry(DpopFilter.DPOP_JKT_ATTRIBUTE, jkt);
    }

    @Test
    @DisplayName("未携带访问令牌的匿名请求：交由后续 Security 链处理")
    void delegatesAnonymousRequestToSecurityChain() {
        var chain = new RecordingChain();
        filter.filter(exchange(HttpMethod.GET, "/auth/v2/accounts/login", null, null), chain).block();
        assertThat(chain.called).isTrue();
    }

    @Test
    @DisplayName("OPTIONS 预检：放行")
    void skipsOptions() {
        var chain = new RecordingChain();
        filter.filter(exchange(HttpMethod.OPTIONS, PATH, null, null), chain).block();
        assertThat(chain.called).isTrue();
    }

    @Test
    @DisplayName("htm 与请求方法不一致：401")
    void rejectsWrongMethod() {
        String token = accessToken(jkt);
        String dpop = proof("POST", PATH, DpopUtils.ath(token),
                Instant.now().getEpochSecond(), "jti-method");
        assertRejected(exchange(HttpMethod.GET, PATH, dpop, token), "请求方法不匹配");
    }

    @Test
    @DisplayName("htu 与请求路径不一致：401")
    void rejectsWrongPath() {
        String token = accessToken(jkt);
        String dpop = proof("GET", "/course/v2/courses/2", DpopUtils.ath(token),
                Instant.now().getEpochSecond(), "jti-path");
        assertRejected(exchange(HttpMethod.GET, PATH, dpop, token), "请求路径不匹配");
    }

    @Test
    @DisplayName("iat 超出时间窗：401")
    void rejectsIatOutsideWindow() {
        String token = accessToken(jkt);
        String dpop = proof("GET", PATH, DpopUtils.ath(token),
                Instant.now().getEpochSecond() - WINDOW - 100, "jti-iat");
        assertRejected(exchange(HttpMethod.GET, PATH, dpop, token), "请求时间与服务器偏差过大");
    }

    @Test
    @DisplayName("ath 不是该访问令牌的哈希：401")
    void rejectsWrongAth() {
        String token = accessToken(jkt);
        String dpop = proof("GET", PATH, DpopUtils.ath("some-other-token"),
                Instant.now().getEpochSecond(), "jti-ath");
        assertRejected(exchange(HttpMethod.GET, PATH, dpop, token), "证明与访问令牌不匹配");
    }

    @Test
    @DisplayName("令牌没有 cnf.jkt：401（带了 proof 就必须绑定）")
    void rejectsTokenWithoutCnf() {
        String token = accessToken(null);
        String dpop = proof("GET", PATH, DpopUtils.ath(token),
                Instant.now().getEpochSecond(), "jti-no-cnf");
        assertRejected(exchange(HttpMethod.GET, PATH, dpop, token), "令牌与 DPoP 证明不匹配");
    }

    @Test
    @DisplayName("令牌 cnf.jkt 与 proof jkt 不一致：401")
    void rejectsJktMismatch() {
        String token = accessToken("another-jkt");
        String dpop = proof("GET", PATH, DpopUtils.ath(token),
                Instant.now().getEpochSecond(), "jti-jkt");
        assertRejected(exchange(HttpMethod.GET, PATH, dpop, token), "令牌与 DPoP 证明不匹配");
    }

    @Test
    @DisplayName("proof 不是合法 JWT：401")
    void rejectsMalformedProof() {
        assertRejected(exchange(HttpMethod.GET, PATH, "garbage", accessToken(jkt)),
                "DPoP 证明校验失败");
    }

    @Test
    @DisplayName("refresh token 不能带 proof 当 access token 用：401")
    void rejectsNonAccessToken() {
        String token = accessToken(jkt, "refresh");
        String dpop = proof("GET", PATH, DpopUtils.ath(token),
                Instant.now().getEpochSecond(), "jti-refresh");
        assertRejected(exchange(HttpMethod.GET, PATH, dpop, token), "访问令牌无效");
    }

    @Test
    @DisplayName("jti 重复（Redis SETNX 返回 false）：401，且不进入业务链")
    void rejectsReplay() {
        when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class)))
                .thenReturn(Mono.just(false));
        String token = accessToken(jkt);
        String dpop = proof("GET", PATH, DpopUtils.ath(token),
                Instant.now().getEpochSecond(), "jti-replay");
        assertRejected(exchange(HttpMethod.GET, PATH, dpop, token), "jti 重复");
    }

    // ==================== helpers ====================

    private void assertRejected(MockServerWebExchange exchange, String expectedMessage) {
        var chain = new RecordingChain();
        filter.filter(exchange, chain).block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(exchange.getResponse().getBodyAsString().block())
                .contains("\"code\":401")
                .contains(expectedMessage);
        assertThat(chain.called).isFalse();
    }

    private MockServerWebExchange exchange(HttpMethod method, String path, String dpop, String token) {
        MockServerHttpRequest.BaseBuilder<?> builder =
                MockServerHttpRequest.method(method, URI.create(path));
        if (dpop != null) {
            builder.header(AuthConstants.DPOP_HEADER, dpop);
        }
        if (token != null) {
            builder.header(AuthConstants.AUTHORIZATION_HEADER, "Bearer " + token);
        }
        return MockServerWebExchange.from(builder.build());
    }

    private String accessToken(String cnfJkt) {
        return accessToken(cnfJkt, AuthConstants.TOKEN_TYPE_ACCESS);
    }

    /** 构造 access token（HMAC 只为可解码，DpopFilter 只解码不验签）。 */
    private String accessToken(String cnfJkt, String tokenType) {
        var builder = JWT.create()
                .withClaim(AuthConstants.CLAIM_TOKEN_TYPE, tokenType)
                .withClaim(AuthConstants.CLAIM_USER_ID, 1001L)
                .withExpiresAt(Instant.now().plusSeconds(120));
        if (cnfJkt != null) {
            builder.withClaim(AuthConstants.CLAIM_CNF, Map.of("jkt", cnfJkt));
        }
        return builder.sign(Algorithm.HMAC256("unit-test-secret"));
    }

    /** 用真实 P-256 私钥签一个 DPoP proof，header 带公钥 jwk。 */
    private String proof(String htm, String htu, String ath, long iat, String jti) {
        ECPublicKey publicKey = (ECPublicKey) keyPair.getPublic();
        Map<String, Object> jwk = new LinkedHashMap<>();
        jwk.put("kty", "EC");
        jwk.put("crv", "P-256");
        jwk.put("x", coordinate(publicKey.getW().getAffineX()));
        jwk.put("y", coordinate(publicKey.getW().getAffineY()));

        Map<String, Object> header = new LinkedHashMap<>();
        header.put("typ", "dpop+jwt");
        header.put("jwk", jwk);

        return JWT.create()
                .withHeader(header)
                .withClaim("htm", htm)
                .withClaim("htu", htu)
                .withClaim("iat", iat)
                .withClaim("jti", jti)
                .withClaim("ath", ath)
                .sign(Algorithm.ECDSA256(publicKey, (ECPrivateKey) keyPair.getPrivate()));
    }

    /** EC 坐标固定 32 字节 base64url（无填充），与 DpopUtils 的解析约定一致。 */
    private static String coordinate(BigInteger value) {
        byte[] bytes = value.toByteArray();
        int offset = bytes.length > 32 && bytes[0] == 0 ? 1 : 0;
        int length = Math.min(bytes.length - offset, 32);
        byte[] fixed = new byte[32];
        System.arraycopy(bytes, bytes.length - length, fixed, 32 - length, length);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(fixed);
    }

    /** 记录业务链是否被调用的 WebFilterChain。 */
    private static final class RecordingChain implements WebFilterChain {

        private boolean called;

        @Override
        public Mono<Void> filter(ServerWebExchange exchange) {
            called = true;
            return Mono.empty();
        }
    }
}
