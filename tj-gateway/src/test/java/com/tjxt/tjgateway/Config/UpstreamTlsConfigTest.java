package com.tjxt.tjgateway.Config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.core.io.DefaultResourceLoader;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 网关下游 TLS 的最小验证：同一个 PEM 三件套能不能被 Netty 解析成可用的客户端上下文。
 *
 * <p>这一步值得单独测，因为它的失败方式很隐蔽：Spring Boot 的 PEM bundle 只吃
 * <b>PKCS#8</b> 私钥，而 openssl 默认产出的是 SEC1（{@code BEGIN EC PRIVATE KEY}）。
 * 配错时启动报的是「Could not load private key」，看起来像路径或口令问题。
 * 这里用与运行期完全相同的「证书 + 私钥 + CA」组合真的建一次 SslContext。
 */
class UpstreamTlsConfigTest {

    @TempDir
    Path tempDir;

    @Test
    void buildsClientSslContextFromCertificateTriple() throws Exception {
        issueCertificate(tempDir, "gateway-service");

        HttpClientCustomizer customizer = new UpstreamTlsConfig().upstreamMtlsCustomizer(
                properties(tempDir), new DefaultResourceLoader());

        // 没有抛异常就说明三件套都被真实解析了：CA 进了 trustManager，证书+私钥进了 keyManager
        assertThat(customizer).isNotNull();
    }

    @Test
    void failsWithAnActionableMessageWhenFilesAreMissing() {
        UpstreamTlsProperties properties = new UpstreamTlsProperties();
        properties.setEnabled(true);
        properties.setCa(tempDir.resolve("nope-ca.crt").toUri().toString());
        properties.setClientCertificate(tempDir.resolve("nope.crt").toUri().toString());
        properties.setClientKey(tempDir.resolve("nope.key").toUri().toString());

        assertThatThrownBy(() -> new UpstreamTlsConfig()
                .upstreamMtlsCustomizer(properties, new DefaultResourceLoader()))
                .hasMessageContaining("gw.upstream-tls.ca")
                .hasMessageContaining("不存在");
    }

    private UpstreamTlsProperties properties(Path dir) {
        UpstreamTlsProperties properties = new UpstreamTlsProperties();
        properties.setEnabled(true);
        properties.setCa(dir.resolve("internal-ca.crt").toUri().toString());
        properties.setClientCertificate(dir.resolve("gateway-service.crt").toUri().toString());
        properties.setClientKey(dir.resolve("gateway-service.key").toUri().toString());
        return properties;
    }

    /** 与 tj-common 的 TestPki 同样的做法：用 JDK 自带 keytool 现场签发，不提交任何密钥材料。 */
    static void issueCertificate(Path dir, String commonName) throws Exception {
        String password = "changeit";
        Path store = dir.resolve("gateway.p12");
        String safeName = commonName.replaceAll("[^A-Za-z0-9.-]", "-");

        String keytool = Path.of(System.getProperty("java.home"), "bin",
                Files.isRegularFile(Path.of(System.getProperty("java.home"), "bin", "keytool.exe"))
                        ? "keytool.exe" : "keytool").toString();

        run(keytool, "-genkeypair", "-alias", "svc", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=" + commonName,
                "-ext", "SAN=dns:localhost,ip:127.0.0.1,dns:" + safeName,
                "-validity", "3650", "-storetype", "PKCS12",
                "-keystore", store.toString(), "-storepass", password, "-keypass", password);

        Path ca = dir.resolve("internal-ca.crt");
        run(keytool, "-exportcert", "-alias", "svc", "-keystore", store.toString(),
                "-storepass", password, "-rfc", "-file", ca.toString());
        Files.copy(ca, dir.resolve(safeName + ".crt"));

        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store)) {
            keyStore.load(in, password.toCharArray());
        }
        PrivateKey key = (PrivateKey) keyStore.getKey("svc", password.toCharArray());
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(key.getEncoded());
        Files.writeString(dir.resolve(safeName + ".key"),
                "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----\n",
                StandardCharsets.US_ASCII);
    }

    private static void run(String executable, String... args) throws Exception {
        String[] command = new String[args.length + 1];
        command[0] = executable;
        System.arraycopy(args, 0, command, 1, args.length);

        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output;
        try (InputStream in = process.getInputStream()) {
            output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        if (process.waitFor() != 0) {
            throw new IllegalStateException("keytool 失败：" + output);
        }
    }
}
