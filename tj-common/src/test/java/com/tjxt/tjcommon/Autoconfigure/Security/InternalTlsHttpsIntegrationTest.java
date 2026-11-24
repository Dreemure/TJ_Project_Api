package com.tjxt.tjcommon.Autoconfigure.Security;

import com.tjxt.tlsprobe.TlsProbeApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端验证「同一份代码，有证书走 HTTPS + mTLS、没证书走 HTTP」。
 *
 * <p>为什么值得起真实 Tomcat：单测只能证明决策对象是对的，
 * 但这条链路上真正容易坏的恰恰是决策之后的东西 —— PEM 必须解析得动、
 * {@code server.ssl.bundle} 必须指对、客户端证书文件名必须和 {@code spring.application.name} 对得上、
 * 应用层的 CN 授权必须能把关。这些只有真的握一次手、真的发一次请求才会暴露。
 */
class InternalTlsHttpsIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final String KEY_PASSWORD = "changeit";

    @TempDir
    Path tempDir;

    /**
     * 正向用例必须**带客户端证书**：2026-11 起证书齐全时默认就是 mTLS，
     * 不带证书的请求在 TLS 层被要求、在应用层被 CN 授权过滤器拒掉（403）。
     * 这条本身就是「默认档是 mTLS 而不是只加密」的证据。
     */
    @Test
    void servesHttpsWithMutualTlsWhenCertificateTripleIsPresent() throws Exception {
        Path keys = Files.createDirectories(tempDir.resolve("with-keys"));
        TestPki.issue(keys, "test-service");

        try (ConfigurableApplicationContext context = start(keys, "--tj.mtls.http-allowed-callers[0]=test-service")) {
            int port = port(context);
            HttpClient client = mutualTlsClient(keys);

            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(URI.create("https://localhost:" + port + "/ping"))
                            .timeout(TIMEOUT)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).contains("pong");
            assertThat(context.getEnvironment().getProperty("server.ssl.enabled")).isEqualTo("true");
            // 占位符已解析成最终值：默认档就是 mTLS，不是「只加密」
            assertThat(context.getEnvironment().getProperty("spring.grpc.server.ssl.client-auth"))
                    .isEqualTo("require");
            assertThat(context.getEnvironment().getProperty("tj.mtls.enabled")).isEqualTo("true");
        }
    }

    @Test
    void rejectsRequestsWithoutClientCertificate() throws Exception {
        Path keys = Files.createDirectories(tempDir.resolve("with-keys-no-client-cert"));
        TestPki.issue(keys, "test-service");

        try (ConfigurableApplicationContext context = start(keys)) {
            int port = port(context);
            // 只信任服务端证书、但不出示客户端证书的客户端
            HttpClient client = serverOnlyTrustingClient(keys);

            HttpResponse<String> response = client.send(
                    HttpRequest.newBuilder(URI.create("https://localhost:" + port + "/ping"))
                            .timeout(TIMEOUT)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());

            // TLS 层是 want（放行无证书连接），身份由应用层过滤器补上 —— 所以这里是 403 而不是握手失败
            assertThat(response.statusCode()).isEqualTo(403);
            assertThat(response.body()).contains("缺少客户端证书");
        }
    }

    @Test
    void samePortRejectsPlainHttpWhenTlsIsOn() throws Exception {
        Path keys = Files.createDirectories(tempDir.resolve("with-keys-http-probe"));
        TestPki.issue(keys, "test-service");

        try (ConfigurableApplicationContext context = start(keys)) {
            int port = port(context);

            // 明文请求打到 TLS 端口必须进不了应用 —— 这条断言才是「真的加密了」的证据。
            // 只断言 HTTPS 能通是不够的：一个同时监听两种协议的端口也能过那条。
            // 具体表现取决于容器：Netty 直接断连（IOException），Tomcat 回 400 Bad Request。
            // 所以只断言「拿不到业务响应」，不锁死某一种容器行为。
            int status = -1;
            try {
                status = HttpClient.newHttpClient().send(
                                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/ping"))
                                        .timeout(TIMEOUT)
                                        .GET()
                                        .build(),
                                HttpResponse.BodyHandlers.ofString())
                        .statusCode();
            } catch (java.io.IOException expected) {
                // 连接被拒 / 无法建立明文会话：同样算通过
            }
            assertThat(status).isNotEqualTo(200);
        }
    }

    @Test
    void fallsBackToHttpWhenKeysAreMissing() throws Exception {
        Path keys = Files.createDirectories(tempDir.resolve("without-keys"));

        try (ConfigurableApplicationContext context = start(keys)) {
            int port = port(context);

            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/ping"))
                            .timeout(TIMEOUT)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).contains("pong");
            // 没证书时必须「一个 TLS 键都不写」，行为与改造前完全一致
            assertThat(context.getEnvironment().getProperty("server.ssl.enabled")).isNull();
            assertThat(context.getEnvironment().getProperty("spring.ssl.bundle.pem.internal.keystore.certificate"))
                    .isNull();
        }
    }

    @Test
    void explicitSwitchStillWinsOverDetection() throws Exception {
        Path keys = Files.createDirectories(tempDir.resolve("with-keys-forced-off"));
        TestPki.issue(keys, "test-service");

        // 证书齐全，但显式 TJ_TLS_ENABLED=false：必须听人的，而不是自作主张加密
        try (ConfigurableApplicationContext context = start(keys, "--TJ_TLS_ENABLED=false")) {
            int port = port(context);

            HttpResponse<String> response = HttpClient.newHttpClient().send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/ping"))
                            .timeout(TIMEOUT)
                            .GET()
                            .build(),
                    HttpResponse.BodyHandlers.ofString());

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(context.getEnvironment().getProperty("server.ssl.enabled")).isNull();
        }
    }

    private ConfigurableApplicationContext start(Path keyDirectory, String... extraArgs) {
        SpringApplication application = new SpringApplication(TlsProbeApplication.class);
        application.setBannerMode(org.springframework.boot.Banner.Mode.OFF);

        Map<String, Object> defaults = new LinkedHashMap<>();
        // 让这次启动完全不依赖外部中间件：只关心 Web 服务器 + SSL 绑定
        defaults.put("spring.datasource.url", "jdbc:h2:mem:tlsprobe;DB_CLOSE_DELAY=-1");
        defaults.put("spring.datasource.username", "sa");
        defaults.put("spring.datasource.password", "");
        defaults.put("tj.cache.enabled", "false");
        defaults.put("powerjob.worker.enabled", "false");
        defaults.put("spring.grpc.server.port", "0");
        application.setDefaultProperties(defaults);

        String[] args = new String[3 + extraArgs.length];
        args[0] = "--server.port=0";
        args[1] = "--spring.application.name=test-service";
        args[2] = "--tj.security.internal-tls.key-directory=" + keyDirectory.toAbsolutePath();
        System.arraycopy(extraArgs, 0, args, 3, extraArgs.length);

        return application.run(args);
    }

    private static int port(ConfigurableApplicationContext context) {
        return ((WebServerApplicationContext) context).getWebServer().getPort();
    }

    /** 双向认证客户端：信任测试 CA，并出示测试客户端证书。 */
    private static HttpClient mutualTlsClient(Path keys) throws Exception {
        X509Certificate certificate = certificate(keys.resolve("test-service.crt"));

        KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
        keyStore.load(null, null);
        keyStore.setKeyEntry("client", privateKey(keys.resolve("test-service.key")),
                KEY_PASSWORD.toCharArray(), new Certificate[]{certificate});
        KeyManagerFactory keyManagerFactory =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keyManagerFactory.init(keyStore, KEY_PASSWORD.toCharArray());

        return client(keyManagerFactory.getKeyManagers(), trustManagers(keys));
    }

    /** 只信任服务端、不出示客户端证书：用来证明 mTLS 真的在把关。 */
    private static HttpClient serverOnlyTrustingClient(Path keys) throws Exception {
        return client(null, trustManagers(keys));
    }

    private static HttpClient client(javax.net.ssl.KeyManager[] keyManagers,
                                     javax.net.ssl.TrustManager[] trustManagers) throws Exception {
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(keyManagers, trustManagers, null);
        return HttpClient.newBuilder()
                .sslContext(sslContext)
                .connectTimeout(TIMEOUT)
                .build();
    }

    private static javax.net.ssl.TrustManager[] trustManagers(Path keys) throws Exception {
        KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        trustStore.load(null, null);
        trustStore.setCertificateEntry("probe", certificate(keys.resolve("internal-ca.crt")));
        TrustManagerFactory trustManagerFactory =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trustManagerFactory.init(trustStore);
        return trustManagerFactory.getTrustManagers();
    }

    private static X509Certificate certificate(Path pem) throws Exception {
        try (InputStream in = Files.newInputStream(pem)) {
            return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
        }
    }

    private static PrivateKey privateKey(Path pem) throws Exception {
        String content = Files.readString(pem, StandardCharsets.US_ASCII)
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        byte[] der = Base64.getDecoder().decode(content);
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
    }
}
