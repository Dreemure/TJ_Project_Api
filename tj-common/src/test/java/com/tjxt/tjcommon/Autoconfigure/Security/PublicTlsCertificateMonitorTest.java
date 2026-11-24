package com.tjxt.tjcommon.Autoconfigure.Security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import java.io.InputStream;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 公网入口证书探测的测试。
 *
 * <p>为什么值得单独测：这条检查唯一的价值就是「在证书过期之前说一句话」。
 * 如果它把「连不上」当成「证书还有效」、或者在证书已过期时因为握手被拒而报 UNKNOWN，
 * 那就等于没做 —— 而且没人会发现，直到客户端开始报错。
 *
 * <p>所以这里的用例刻意覆盖了：正常证书、快到期证书、端口不通、端点写错、无端点，
 * 以及「Gauge 必须读缓存、不能在抓取时现连」。
 */
class PublicTlsCertificateMonitorTest {

    private static final String KEY_PASSWORD = "changeit";

    @TempDir
    Path tempDir;

    @Test
    void readsTheCertificateActuallyServedOnTheEndpoint() throws Exception {
        Path keys = Files.createDirectories(tempDir.resolve("normal"));
        TestPki.issue(keys, "api.example.com");

        try (SSLServerSocket server = startTlsServer(keys)) {
            PublicTlsCertificateMonitor monitor = monitor(
                    List.of("localhost:" + server.getLocalPort()), 30);
            monitor.refreshNow();

            PublicTlsCertificateMonitor.EndpointReport report = monitor.reports().get(0);
            assertThat(report.status()).isEqualTo("OK");
            assertThat(report.subject()).contains("api.example.com");
            assertThat(report.daysRemaining()).isGreaterThan(3000);
            assertThat(report.error()).isNull();
        }
    }

    @Test
    void warnsWhenTheCertificateExpiresWithinTheWindow() throws Exception {
        Path keys = Files.createDirectories(tempDir.resolve("short"));
        // 1 天有效期的证书：正是"快到日子了"要被抓出来的场景
        TestPki.issue(keys, "api.example.com", 1);

        try (SSLServerSocket server = startTlsServer(keys)) {
            PublicTlsCertificateMonitor monitor = monitor(
                    List.of("localhost:" + server.getLocalPort()), 30);
            monitor.refreshNow();

            PublicTlsCertificateMonitor.EndpointReport report = monitor.reports().get(0);
            assertThat(report.status()).isEqualTo("WARNING");
            assertThat(report.daysRemaining()).isLessThanOrEqualTo(1);
        }
    }

    @Test
    void reportsUnknownWithoutThrowingWhenTheEndpointIsDown() throws Exception {
        int closedPort = freePort();
        PublicTlsCertificateMonitor monitor = monitor(List.of("localhost:" + closedPort), 30);

        monitor.refreshNow();

        PublicTlsCertificateMonitor.EndpointReport report = monitor.reports().get(0);
        assertThat(report.status()).isEqualTo("UNKNOWN");
        assertThat(report.error()).isNotBlank();
        // 监控不能把应用带崩：这里是"报错"而不是"抛异常"
        assertThat(report.notAfter()).isNull();
    }

    @Test
    void rejectsMalformedEndpointInsteadOfGuessing() {
        PublicTlsCertificateMonitor monitor = monitor(List.of("api.example.com:not-a-port"), 30);

        monitor.refreshNow();

        assertThat(monitor.reports().get(0).status()).isEqualTo("UNKNOWN");
        assertThat(monitor.reports().get(0).error()).contains("端口");
    }

    @Test
    void endpointParsingDefaultsToPort443AndSupportsIpv6() {
        assertThat(PublicTlsCertificateMonitor.HostPort.parse("api.example.com"))
                .isEqualTo(new PublicTlsCertificateMonitor.HostPort("api.example.com", 443));
        assertThat(PublicTlsCertificateMonitor.HostPort.parse("api.example.com:8443"))
                .isEqualTo(new PublicTlsCertificateMonitor.HostPort("api.example.com", 8443));
        // 方括号形式（IPv6 必须这样写才能带端口）
        assertThat(PublicTlsCertificateMonitor.HostPort.parse("[::1]:8443"))
                .isEqualTo(new PublicTlsCertificateMonitor.HostPort("::1", 8443));
    }

    @Test
    void gaugeReadsTheCacheInsteadOfHittingTheNetworkOnScrape() throws Exception {
        Path keys = Files.createDirectories(tempDir.resolve("gauge"));
        TestPki.issue(keys, "api.example.com");
        String endpoint;

        try (SSLServerSocket server = startTlsServer(keys)) {
            endpoint = "localhost:" + server.getLocalPort();
            PublicTlsCheckProperties properties = properties(List.of(endpoint), 30);
            PublicTlsCertificateMonitor monitor = new PublicTlsCertificateMonitor(properties);
            SimpleMeterRegistry registry = new SimpleMeterRegistry();
            new PublicTlsCheckAutoConfiguration()
                    .publicTlsCertificateRemainingDaysBinder(monitor, properties)
                    .bindTo(registry);

            // 还没探测过：明确返回 -1（区别于"今天到期"的 0）
            assertThat(registry.get("tls.public.certificate.remaining.days")
                    .tag("endpoint", endpoint).gauge().value()).isEqualTo(-1d);

            monitor.refreshNow();

            assertThat(registry.get("tls.public.certificate.remaining.days")
                    .tag("endpoint", endpoint).gauge().value()).isGreaterThan(3000d);
        }
    }

    @Test
    void staysQuietWhenNoEndpointIsConfigured() {
        PublicTlsCertificateMonitor monitor = monitor(List.of(), 30);

        monitor.afterPropertiesSet();
        monitor.destroy();

        assertThat(monitor.reports()).isEmpty();
    }

    private PublicTlsCertificateMonitor monitor(List<String> endpoints, long warnBeforeDays) {
        // 测试里不启动调度线程：用 refreshNow() 显式控制探测时机，避免和后台线程抢同一个缓存
        return new PublicTlsCertificateMonitor(properties(endpoints, warnBeforeDays));
    }

    private static PublicTlsCheckProperties properties(List<String> endpoints, long warnBeforeDays) {
        PublicTlsCheckProperties properties = new PublicTlsCheckProperties();
        properties.setEnabled(true);
        properties.setEndpoints(endpoints);
        properties.setWarnBeforeDays(warnBeforeDays);
        properties.setCheckInterval(Duration.ofHours(6));
        properties.setTimeout(Duration.ofSeconds(5));
        return properties;
    }

    /** 起一个只会握手的 TLS 服务端：探测只需要证书，不需要说 HTTP。 */
    private static SSLServerSocket startTlsServer(Path keys) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(keys.resolve("probe.p12"))) {
            keyStore.load(in, KEY_PASSWORD.toCharArray());
        }
        KeyManagerFactory keyManagerFactory =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keyManagerFactory.init(keyStore, KEY_PASSWORD.toCharArray());

        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keyManagerFactory.getKeyManagers(), null, null);

        SSLServerSocket server = (SSLServerSocket) context.getServerSocketFactory().createServerSocket(0);
        Thread acceptor = new Thread(() -> {
            while (!server.isClosed()) {
                try (SSLSocket socket = (SSLSocket) server.accept()) {
                    socket.startHandshake();
                } catch (Exception stopped) {
                    return;
                }
            }
        }, "test-tls-acceptor");
        acceptor.setDaemon(true);
        acceptor.start();
        return server;
    }

    private static int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
