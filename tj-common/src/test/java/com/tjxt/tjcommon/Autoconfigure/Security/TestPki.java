package com.tjxt.tjcommon.Autoconfigure.Security;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.util.Base64;

/**
 * 测试专用的自签名 PKI：用 JDK 自带的 {@code keytool} 现场生成，仓库里不存任何密钥材料。
 *
 * <p>为什么不用仓库里的 {@code docker/tls/*.crt}：那是运行时材料、被 .gitignore 排除，
 * CI 上根本不存在。测试必须能在干净检出上自己造出证书，否则「有证书」这条分支等于没测。
 */
final class TestPki {

    private static final String STORE_PASSWORD = "changeit";

    private TestPki() {
    }

    /**
     * 在 {@code dir} 下生成 {@code internal-ca.crt} / {@code <commonName>.crt} / {@code <commonName>.key}。
     *
     * <p>单机自签场景里「CA」和「服务证书」是同一张证书 —— 自动探测只关心这三个文件是否存在，
     * 而信任链在这里就是自己签自己。
     */
    static void issue(Path dir, String commonName) throws Exception {
        issue(dir, commonName, 3650);
    }

    /** 指定有效期的版本：测试"快到期/已过期"这类状态时必须能造出短命证书。 */
    static void issue(Path dir, String commonName, int validityDays) throws Exception {
        Path store = dir.resolve("probe.p12");
        String sanitized = commonName.replaceAll("[^A-Za-z0-9.-]", "-");

        keytool("-genkeypair",
                "-alias", "svc",
                "-keyalg", "RSA",
                "-keysize", "2048",
                "-dname", "CN=" + commonName,
                // 测试用 localhost 发起连接，SAN 必须覆盖它，否则会先失败在主机名校验上，
                // 看起来像 TLS 没配好，其实是证书名字不对。
                "-ext", "SAN=dns:localhost,ip:127.0.0.1,dns:" + sanitized,
                "-validity", String.valueOf(validityDays),
                "-storetype", "PKCS12",
                "-keystore", store.toString(),
                "-storepass", STORE_PASSWORD,
                "-keypass", STORE_PASSWORD);

        Path ca = dir.resolve("internal-ca.crt");
        keytool("-exportcert",
                "-alias", "svc",
                "-keystore", store.toString(),
                "-storepass", STORE_PASSWORD,
                "-rfc",
                "-file", ca.toString());

        Files.copy(ca, dir.resolve(sanitized + ".crt"));
        writePrivateKeyAsPkcs8(store, dir.resolve(sanitized + ".key"));
    }

    /**
     * Spring Boot 的 PEM bundle 只接受 PKCS#8（-----BEGIN PRIVATE KEY-----）；
     * keytool 的 PKCS12 里拿到的是 PrivateKey 对象，导出编码就是 PKCS#8。
     */
    private static void writePrivateKeyAsPkcs8(Path store, Path target) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store)) {
            keyStore.load(in, STORE_PASSWORD.toCharArray());
        }
        PrivateKey key = (PrivateKey) keyStore.getKey("svc", STORE_PASSWORD.toCharArray());
        byte[] encoded = key.getEncoded();
        String base64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(encoded);

        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + base64
                + "\n-----END PRIVATE KEY-----\n";
        Files.writeString(target, pem, StandardCharsets.US_ASCII);
    }

    private static void keytool(String... args) throws Exception {
        Path keytool = keytoolPath();
        String[] command = new String[args.length + 1];
        command[0] = keytool.toString();
        System.arraycopy(args, 0, command, 1, args.length);

        Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .start();
        String output;
        try (InputStream in = process.getInputStream()) {
            output = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        int exit = process.waitFor();
        if (exit != 0) {
            throw new IllegalStateException("keytool 退出码 " + exit + "：" + output);
        }
    }

    private static Path keytoolPath() {
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        Path exe = bin.resolve("keytool.exe");
        if (Files.isRegularFile(exe)) {
            return exe;
        }
        Path plain = bin.resolve("keytool");
        if (Files.isRegularFile(plain)) {
            return plain;
        }
        throw new IllegalStateException("找不到 keytool：" + bin);
    }

    /** 便于测试断言的自签证书内容（信任管理器只需这一张）。 */
    static byte[] certificateBytes(Path dir) throws Exception {
        return Files.readAllBytes(dir.resolve("internal-ca.crt"));
    }

    static ByteArrayInputStream certificateStream(Path dir) throws Exception {
        return new ByteArrayInputStream(certificateBytes(dir));
    }
}
