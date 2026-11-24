package com.tjxt.tjcommon.Autoconfigure.Security;

import org.junit.jupiter.api.Test;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 探测逻辑的纯单元测试：不启动 Spring 上下文，只验证「什么时候该开、什么时候该关」。
 *
 * <p>真正的握手验证在 {@code InternalTlsHttpsIntegrationTest} 里，两者分工：
 * 这里证明决策正确，那里证明决策真的落到了监听端口上。
 */
class InternalTlsEnvironmentPostProcessorTest {

    private static final String APP = "auth-service";
    private static final String KEY_DIR = "docker/tls";

    /** 只把这几个路径当作存在，其余都当作不存在 —— 让"缺哪一件"的用例可以逐项构造。 */
    private static Predicate<String> existing(String... allowed) {
        Set<Path> paths = Set.of(allowed).stream().map(Path::of).map(Path::toAbsolutePath).collect(java.util.stream.Collectors.toSet());
        return candidate -> paths.contains(Path.of(candidate).toAbsolutePath());
    }

    @Test
    void autoEnablesTlsWhenAllThreeFilesExist() {
        String ca = KEY_DIR + "/internal-ca.crt";
        String cert = KEY_DIR + "/" + APP + ".crt";
        String key = KEY_DIR + "/" + APP + ".key";

        InternalTlsEnvironmentPostProcessor.Decision decision = InternalTlsEnvironmentPostProcessor.decide(
                null, null, KEY_DIR, null, null, null, APP, existing(ca, cert, key));

        assertThat(decision.enabled()).isTrue();
        assertThat(decision.mode()).isEqualTo(InternalTlsEnvironmentPostProcessor.Mode.AUTO);
        // 默认路径由 Paths.get 拼出来，Windows 上是反斜杠；显式传入的路径原样保留
        assertThat(Path.of(decision.caPath())).isEqualTo(Path.of(ca));
        assertThat(Path.of(decision.certificatePath())).isEqualTo(Path.of(cert));
        assertThat(Path.of(decision.privateKeyPath())).isEqualTo(Path.of(key));
    }

    @Test
    void autoFallsBackToRepositoryPkiDirectory() {
        // docker/tls 是 docker/tls/gen-internal-pki.ps1 的默认输出；本地跑服务时不必再设路径变量
        String ca = "docker/tls/internal-ca.crt";
        String cert = "docker/tls/" + APP + ".crt";
        String key = "docker/tls/" + APP + ".key";

        InternalTlsEnvironmentPostProcessor.Decision decision = InternalTlsEnvironmentPostProcessor.decide(
                null, null, null, null, null, null, APP, existing(ca, cert, key));

        assertThat(decision.enabled()).isTrue();
        assertThat(Path.of(decision.certificatePath())).isEqualTo(Path.of(cert));
        assertThat(decision.reason()).contains("docker/tls");
    }

    @Test
    void autoStaysPlaintextWhenPrivateKeyIsMissing() {
        String ca = KEY_DIR + "/internal-ca.crt";
        String cert = KEY_DIR + "/" + APP + ".crt";

        InternalTlsEnvironmentPostProcessor.Decision decision = InternalTlsEnvironmentPostProcessor.decide(
                null, "auto", KEY_DIR, null, null, null, APP, existing(ca, cert));

        assertThat(decision.enabled()).isFalse();
        assertThat(decision.reason()).contains("私钥");
    }

    @Test
    void autoStaysPlaintextWhenCaIsMissing() {
        String cert = KEY_DIR + "/" + APP + ".crt";
        String key = KEY_DIR + "/" + APP + ".key";

        InternalTlsEnvironmentPostProcessor.Decision decision = InternalTlsEnvironmentPostProcessor.decide(
                null, null, KEY_DIR, null, null, null, APP, existing(cert, key));

        assertThat(decision.enabled()).isFalse();
        assertThat(decision.reason()).contains("CA");
    }

    @Test
    void autoStaysPlaintextWithoutApplicationName() {
        InternalTlsEnvironmentPostProcessor.Decision decision = InternalTlsEnvironmentPostProcessor.decide(
                null, null, KEY_DIR, null, null, null, " ", path -> true);

        assertThat(decision.enabled()).isFalse();
        assertThat(decision.reason()).contains("spring.application.name");
    }

    @Test
    void explicitSwitchWinsEvenWhenCertificatesExist() {
        InternalTlsEnvironmentPostProcessor.Decision decision = InternalTlsEnvironmentPostProcessor.decide(
                "false", null, KEY_DIR, null, null, null, APP, path -> true);

        assertThat(decision.enabled()).isFalse();
        assertThat(decision.mode()).isEqualTo(InternalTlsEnvironmentPostProcessor.Mode.OFF);
    }

    @Test
    void explicitSwitchWinsEvenWhenCertificatesAreMissing() {
        InternalTlsEnvironmentPostProcessor.Decision decision = InternalTlsEnvironmentPostProcessor.decide(
                "true", null, KEY_DIR, null, null, null, APP, path -> false);

        assertThat(decision.enabled()).isTrue();
        assertThat(decision.mode()).isEqualTo(InternalTlsEnvironmentPostProcessor.Mode.ON);
    }

    @Test
    void forcedOffDoesNotEvenLookAtFiles() {
        InternalTlsEnvironmentPostProcessor.Decision decision = InternalTlsEnvironmentPostProcessor.decide(
                null, "off", KEY_DIR, null, null, null, APP, path -> true);

        assertThat(decision.enabled()).isFalse();
        assertThat(decision.mode()).isEqualTo(InternalTlsEnvironmentPostProcessor.Mode.OFF);
    }

    @Test
    void forcedOnSkipsDetection() {
        InternalTlsEnvironmentPostProcessor.Decision decision = InternalTlsEnvironmentPostProcessor.decide(
                null, "on", KEY_DIR, null, null, null, APP, path -> false);

        assertThat(decision.enabled()).isTrue();
        assertThat(decision.mode()).isEqualTo(InternalTlsEnvironmentPostProcessor.Mode.ON);
    }

    @Test
    void explicitPathsAndFilePrefixAreHonoured() {
        InternalTlsEnvironmentPostProcessor.Decision decision = InternalTlsEnvironmentPostProcessor.decide(
                null, "on", "ignored",
                "file:/etc/tj/ca.crt", "file:/etc/tj/svc.crt", "file:/etc/tj/svc.key",
                APP, path -> false);

        assertThat(decision.caPath()).isEqualTo("/etc/tj/ca.crt");
        assertThat(decision.certificatePath()).isEqualTo("/etc/tj/svc.crt");
        assertThat(decision.privateKeyPath()).isEqualTo("/etc/tj/svc.key");
    }

    @Test
    void defaultFileNamesFollowApplicationName() {
        InternalTlsEnvironmentPostProcessor.Decision decision = InternalTlsEnvironmentPostProcessor.decide(
                null, "on", null, null, null, null, "course-service", path -> false);

        assertThat(decision.caPath()).isEqualTo(Path.of("keys", "internal-ca.crt").toString());
        assertThat(decision.certificatePath()).isEqualTo(Path.of("keys", "course-service.crt").toString());
        assertThat(decision.privateKeyPath()).isEqualTo(Path.of("keys", "course-service.key").toString());
    }

    @Test
    void propertiesCoverEveryHopThatNeedsEncryption() {
        InternalTlsEnvironmentPostProcessor.Decision decision =
                InternalTlsEnvironmentPostProcessor.decide(
                        null, "on", KEY_DIR, null, null, null, APP, path -> true);

        Map<String, Object> properties = InternalTlsEnvironmentPostProcessor.propertiesFor(decision, "auth-service");

        assertThat(properties).containsEntry("TJ_TLS_ENABLED", "true");
        // 证书三件套都指向绝对 file URI：相对路径在不同工作目录下解析结果不同，启动期最容易踩
        assertThat(properties)
                .containsEntry("spring.ssl.bundle.pem.internal.keystore.certificate",
                        Path.of(KEY_DIR, APP + ".crt").toAbsolutePath().toUri().toString())
                .containsEntry("spring.ssl.bundle.pem.internal.keystore.private-key",
                        Path.of(KEY_DIR, APP + ".key").toAbsolutePath().toUri().toString())
                .containsEntry("spring.ssl.bundle.pem.internal.truststore.certificate",
                        Path.of(KEY_DIR, "internal-ca.crt").toAbsolutePath().toUri().toString());
        // HTTP + gRPC 服务端
        assertThat(properties)
                .containsEntry("server.ssl.enabled", "true")
                .containsEntry("server.ssl.bundle", "internal")
                .containsEntry("spring.grpc.server.ssl.enabled", "true")
                .containsEntry("spring.grpc.server.ssl.bundle", "internal");
        // 网关 → 业务服务
        assertThat(properties)
                .containsEntry("gw.upstream-tls.enabled", "true")
                .containsEntry("gw.upstream-tls.ca",
                        Path.of(KEY_DIR, "internal-ca.crt").toAbsolutePath().toUri().toString());
        // 让 Nacos 实例带上 secure 标记，网关的 lb:// 才会解析成 https
        assertThat(properties).containsEntry("spring.cloud.nacos.discovery.secure", "true");
        // 管理端口的探针必须留在 HTTP 上，否则 Pod 永远不 Ready
        assertThat(properties).containsEntry("management.server.ssl.enabled", "false");
    }

    @Test
    void mtlsIsTheDefaultNotJustEncryption() {
        InternalTlsEnvironmentPostProcessor.Decision decision =
                InternalTlsEnvironmentPostProcessor.decide(
                        null, "on", KEY_DIR, null, null, null, APP, path -> true);

        Map<String, Object> properties = InternalTlsEnvironmentPostProcessor.propertiesFor(decision, "auth-service");

        // 只加密不认身份，等于谁都能在 gRPC 上自称任意用户；所以默认档必须是 mTLS。
        // 这三个都是占位符：设了对应环境变量就能临时降档（见 docs/internal-tls.md §0）。
        assertThat(properties)
                .containsEntry("spring.grpc.server.ssl.client-auth", "${TJ_TLS_CLIENT_AUTH:require}")
                .containsEntry("server.ssl.client-auth", "${TJ_HTTP_CLIENT_AUTH:want}")
                .containsEntry("tj.mtls.enabled", "${TJ_MTLS_ENABLED:true}");
    }

    @Test
    void publicEntryDoesNotAskInboundTrafficForClientCertificates() {
        InternalTlsEnvironmentPostProcessor.Decision decision =
                InternalTlsEnvironmentPostProcessor.decide(
                        null, "on", KEY_DIR, null, null, null, "gateway-service", path -> true);

        Map<String, Object> properties =
                InternalTlsEnvironmentPostProcessor.propertiesFor(decision, "gateway-service");

        // 浏览器/小程序拿不到客户端证书，网关入站要求证书会让所有前端连不上
        assertThat(properties).containsEntry("server.ssl.client-auth", "${TJ_HTTP_CLIENT_AUTH:none}");
        // 但它对下游仍然是 mTLS（网关出示自己的客户端证书）
        assertThat(properties)
                .containsEntry("gw.upstream-tls.enabled", "true")
                .containsEntry("gw.upstream-tls.client-certificate",
                        Path.of(KEY_DIR, "gateway-service.crt").toAbsolutePath().toUri().toString());
    }

    @Test
    void grpcClientChannelsOnlyGetSslWhenTheyActuallyHaveATarget() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                "spring.grpc.client.channel.user-service.target", "static://127.0.0.1:11012")));

        Map<String, Object> properties = new java.util.LinkedHashMap<>();
        InternalTlsEnvironmentPostProcessor.putGrpcClientProperties(properties, environment);

        assertThat(properties).containsEntry("spring.grpc.client.channel.user-service.ssl.enabled", "true");
        assertThat(properties).containsEntry("spring.grpc.client.channel.user-service.ssl.bundle", "internal");
        // 没有 target 的通道一个键都不该被写：否则 spring-grpc 会报"找不到地址"
        assertThat(properties.keySet())
                .noneMatch(key -> key.contains("auth-service"))
                .noneMatch(key -> key.contains("trade-service"));
        assertThat(properties.keySet()).noneMatch(key -> key.startsWith("spring.grpc.client.channel.pay-service"));
    }

    @Test
    void processorIsRegisteredUnderTheBoot4Key() throws Exception {
        // spring.factories 里漏注册 / 键名写错（旧键 org.springframework.boot.env.*）是这类扩展点
        // 最典型的静默失效：代码对，但从不执行。所以直接对文件内容做断言。
        String factories = new org.springframework.core.io.ClassPathResource("META-INF/spring.factories")
                .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        assertThat(factories).contains("org.springframework.boot.EnvironmentPostProcessor=");
        assertThat(factories)
                .contains("com.tjxt.tjcommon.Autoconfigure.Security.InternalTlsEnvironmentPostProcessor");
        assertThat(factories).doesNotContain("org.springframework.boot.env.EnvironmentPostProcessor=");
    }
}
