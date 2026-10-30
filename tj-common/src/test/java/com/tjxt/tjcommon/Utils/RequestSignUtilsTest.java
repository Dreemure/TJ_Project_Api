package com.tjxt.tjcommon.Utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RequestSignUtils} 的往返测试（协议见 {@code docs/request-signing.md}）。
 *
 * <h3>为什么这个测试必须有</h3>
 * <p>P1363 ↔ DER 的转换有两个**只在特定随机值下才触发**的分支：
 * <ol>
 *   <li>{@code r} 或 {@code s} 的最高位为 1 → DER 必须补 {@code 0x00}（长度变 33）；</li>
 *   <li>{@code r} 或 {@code s} 的高位字节为 0 → DER 要去掉前导零，转回 P1363 时要**左补零**。</li>
 * </ol>
 * 这两个分支在单次签名里出现的概率不高，手工测几次很可能一次都不碰到 ——
 * 于是"本地测通过、上线偶发验签失败"就成了经典事故。
 * 所以 {@link #randomSignaturesRoundTripAllBranches()} 跑多轮随机签名，
 * 用数量把这两个分支覆盖到。</p>
 *
 * <h3>测试策略：不 mock，用真密钥真签名</h3>
 * <p>本测试直接用 JDK 生成 P-256 密钥并签名（JDK 产出 DER），
 * 再走"DER → P1363 → Base64url → 解码 → P1363 → DER → verify"这条与服务端完全一致的链路。
 * 这样测的是真实密码学行为，而不是我对自己实现的假设。</p>
 */
class RequestSignUtilsTest {

    /** 与服务端登记/验签一致的曲线 */
    private static KeyPair newP256KeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    /** 模拟客户端：用私钥对规范串签名，产出 DER（JDK 的行为） */
    private static byte[] signDer(ECPrivateKey privateKey, String data) throws Exception {
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(privateKey);
        signature.update(data.getBytes(StandardCharsets.UTF_8));
        return signature.sign();
    }

    /** 构造一个带查询串的规范串（查询串故意乱序，用于验证排序） */
    private static String canonicalOf(String path, String timestamp, String nonce) {
        Map<String, List<String>> query = new LinkedHashMap<>();
        query.put("sort", List.of("hot"));
        query.put("pageNo", List.of("1"));
        query.put("categoryId", List.of("2"));
        return RequestSignUtils.buildCanonicalString("get", path, query, timestamp, nonce);
    }

    // ==================== 规范字符串 ====================

    @Test
    @DisplayName("规范串：method 转大写、查询串按 key 排序、五段用 LF 分隔")
    void canonicalStringFormat() {
        String canonical = canonicalOf("/search/v2/courses/portal", "1791883116", "a1b2c3d4e5f60718");

        // 五段、无末尾换行、查询串已排序
        assertEquals("/search/v2/courses/portal\n"
                        + "categoryId=2&pageNo=1&sort=hot\n"
                        + "1791883116\n"
                        + "a1b2c3d4e5f60718",
                canonical.substring(canonical.indexOf('\n') + 1),
                "method 之后的部分应为：path / 排序后的 query / timestamp / nonce");

        assertTrue(canonical.startsWith("GET\n"), "method 必须大写");
        assertFalse(canonical.endsWith("\n"), "末尾不能有换行");
        assertEquals(4, canonical.chars().filter(ch -> ch == '\n').count(), "五段之间恰好 4 个 LF");
    }

    @Test
    @DisplayName("查询串排序：不同书写顺序必须得到同一规范串（否则会出现偶发验签失败）")
    void queryOrderDoesNotMatter() {
        Map<String, List<String>> a = new LinkedHashMap<>();
        a.put("a", List.of("1"));
        a.put("b", List.of("2"));
        Map<String, List<String>> b = new LinkedHashMap<>();
        b.put("b", List.of("2"));
        b.put("a", List.of("1"));

        assertEquals(RequestSignUtils.buildCanonicalString("GET", "/x", a, "1", "n"),
                RequestSignUtils.buildCanonicalString("GET", "/x", b, "1", "n"));
    }

    @Test
    @DisplayName("查询串边界：null / 空 map / 只有 key 无 value / 多值")
    void queryEdgeCases() {
        assertEquals("", RequestSignUtils.canonicalQuery(null));
        assertEquals("", RequestSignUtils.canonicalQuery(Map.of()));

        Map<String, List<String>> onlyKey = new LinkedHashMap<>();
        onlyKey.put("debug", List.of());
        assertEquals("debug", RequestSignUtils.canonicalQuery(onlyKey),
                "只有 key 没有 value 也要参与签名，否则可被偷偷增删");

        Map<String, List<String>> multi = new LinkedHashMap<>();
        multi.put("tag", List.of("b", "a"));
        assertEquals("tag=a&tag=b", RequestSignUtils.canonicalQuery(multi),
                "同名 key 按 value 升序");
    }

    // ==================== 往返验签 ====================

    @Test
    @DisplayName("往返：客户端 DER → P1363 → Base64url → 服务端验签通过")
    void roundTripThroughBase64Url() throws Exception {
        KeyPair keyPair = newP256KeyPair();
        String canonical = canonicalOf("/search/v2/courses/portal", "1791883116", "nonce0001");

        byte[] p1363 = RequestSignUtils.derToP1363(signDer((ECPrivateKey) keyPair.getPrivate(), canonical));
        assertEquals(RequestSignUtils.P1363_SIGNATURE_LENGTH, p1363.length, "P1363 必须定长 64 字节");

        // 真实链路上签名要过 HTTP 头，所以必须验证 Base64url 往返
        String encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(p1363);
        assertFalse(encoded.contains("+") || encoded.contains("/") || encoded.contains("="),
                "Base64url 无 padding，才能安全放进 HTTP 头");

        assertTrue(RequestSignUtils.verifyP1363((ECPublicKey) keyPair.getPublic(), canonical,
                Base64.getUrlDecoder().decode(encoded)));
    }

    @Test
    @DisplayName("随机签名多轮往返：覆盖 r/s 前导零与补零两个分支")
    void randomSignaturesRoundTripAllBranches() throws Exception {
        KeyPair keyPair = newP256KeyPair();
        ECPublicKey publicKey = (ECPublicKey) keyPair.getPublic();
        ECPrivateKey privateKey = (ECPrivateKey) keyPair.getPrivate();

        // 轮数取够大：让"最高位为 1"（概率约 1/2）与"有前导零字节"（概率约 1/256）都必然出现
        final int rounds = 500;
        for (int i = 0; i < rounds; i++) {
            String canonical = canonicalOf("/course/" + i, "17918831" + i, "nonce" + i);
            byte[] der = signDer(privateKey, canonical);

            byte[] p1363 = RequestSignUtils.derToP1363(der);
            assertEquals(64, p1363.length, "第 " + i + " 轮 P1363 长度不对");
            assertTrue(RequestSignUtils.verifyP1363(publicKey, canonical, p1363),
                    "第 " + i + " 轮往返验签失败（可能是 DER 补零/去零分支处理有误）");

            // 反向再走一遍：P1363 → DER 必须能被 JDK 直接验过
            byte[] backToDer = RequestSignUtils.p1363ToDer(p1363);
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(publicKey);
            verifier.update(canonical.getBytes(StandardCharsets.UTF_8));
            assertTrue(verifier.verify(backToDer),
                    "第 " + i + " 轮 P1363→DER 后再由 JDK 验签失败");
        }
    }

    // ==================== 篡改与异常必须失败 ====================

    @Test
    @DisplayName("篡改任一字段都必须验签失败（这正是签名的意义）")
    void tamperingIsRejected() throws Exception {
        KeyPair keyPair = newP256KeyPair();
        ECPublicKey publicKey = (ECPublicKey) keyPair.getPublic();
        String canonical = canonicalOf("/search/v2/courses/portal", "1791883116", "nonce0001");
        byte[] p1363 = RequestSignUtils.derToP1363(signDer((ECPrivateKey) keyPair.getPrivate(), canonical));

        assertTrue(RequestSignUtils.verifyP1363(publicKey, canonical, p1363), "基线必须通过");

        assertFalse(RequestSignUtils.verifyP1363(publicKey,
                canonical.replace("/search/", "/xearch/"), p1363), "改 path 应失败");
        assertFalse(RequestSignUtils.verifyP1363(publicKey,
                canonical.replace("1791883116", "1791883117"), p1363), "改 timestamp 应失败");
        assertFalse(RequestSignUtils.verifyP1363(publicKey,
                canonical.replace("nonce0001", "nonce0002"), p1363), "改 nonce 应失败");
        assertFalse(RequestSignUtils.verifyP1363(publicKey,
                canonical.replace("categoryId=2&pageNo=1&sort=hot", "pageNo=1&categoryId=2&sort=hot"),
                p1363), "改查询串顺序应失败（证明排序是必需的）");
        assertFalse(RequestSignUtils.verifyP1363(publicKey, canonical + "x", p1363), "追加内容应失败");
    }

    @Test
    @DisplayName("换一把密钥必须失败")
    void wrongKeyIsRejected() throws Exception {
        KeyPair signer = newP256KeyPair();
        KeyPair attacker = newP256KeyPair();
        String canonical = canonicalOf("/pay/v2/pay-orders", "1791883116", "nonce0001");
        byte[] p1363 = RequestSignUtils.derToP1363(signDer((ECPrivateKey) signer.getPrivate(), canonical));

        assertTrue(RequestSignUtils.verifyP1363((ECPublicKey) signer.getPublic(), canonical, p1363));
        assertFalse(RequestSignUtils.verifyP1363((ECPublicKey) attacker.getPublic(), canonical, p1363));
    }

    @Test
    @DisplayName("异常输入必须安全失败：返回 false 而不是抛异常（避免把 500 暴露给外部）")
    void malformedInputFailsSafely() throws Exception {
        KeyPair keyPair = newP256KeyPair();
        ECPublicKey publicKey = (ECPublicKey) keyPair.getPublic();
        String canonical = canonicalOf("/x", "1", "n");
        byte[] valid = RequestSignUtils.derToP1363(signDer((ECPrivateKey) keyPair.getPrivate(), canonical));

        assertFalse(RequestSignUtils.verifyP1363(null, canonical, valid), "公钥为 null");
        assertFalse(RequestSignUtils.verifyP1363(publicKey, null, valid), "规范串为 null");
        assertFalse(RequestSignUtils.verifyP1363(publicKey, canonical, null), "签名为 null");
        assertFalse(RequestSignUtils.verifyP1363(publicKey, canonical, new byte[0]), "空签名");
        assertFalse(RequestSignUtils.verifyP1363(publicKey, canonical, new byte[10]), "长度不对");
        assertFalse(RequestSignUtils.verifyP1363(publicKey, canonical, new byte[64]), "长度对但内容是垃圾");
    }

    @Test
    @DisplayName("P1363→DER 对非法长度应显式报错（这是编程错误，不是验签失败）")
    void p1363ToDerValidatesLength() {
        assertThrows(IllegalArgumentException.class, () -> RequestSignUtils.p1363ToDer(new byte[10]));
        assertThrows(IllegalArgumentException.class, () -> RequestSignUtils.p1363ToDer(null));
        assertNotNull(RequestSignUtils.p1363ToDer(new byte[64]));
    }

    @Test
    @DisplayName("DER→P1363 对非法输入应显式报错")
    void derToP1363ValidatesInput() {
        assertThrows(IllegalArgumentException.class, () -> RequestSignUtils.derToP1363(null));
        assertThrows(IllegalArgumentException.class, () -> RequestSignUtils.derToP1363(new byte[4]));
        // 首字节不是 0x30（SEQUENCE）
        assertThrows(IllegalArgumentException.class, () -> RequestSignUtils.derToP1363(new byte[]{0x02, 0x01, 0x00, 0, 0, 0, 0, 0, 0}));
    }
    // ============================================================
    //  原始查询串规范化（canonicalRawQuery）
    //
    //  这一组用例锁住的是**协议约定**，不是实现细节：
    //  客户端签的是"它实际发出去的百分号编码形态"，所以服务端必须拿原始串，
    //  不能拿 getQueryParams() 那种已解码的值。改回解码版本会让
    //  "中文搜索词 / join(',') 参数"全量 401，而纯英文单词照常通过 ——
    //  是最难查的一类不一致，所以必须有测试盯着。
    // ============================================================

    @Test
    @DisplayName("原始查询串：与客户端一致——保留百分号编码，不解码")
    void canonicalRawQueryKeepsEncoding() {
        // 关键断言：中文/逗号的编码形态被**原样保留**。
        // 若哪天有人改成"先解码再拼"，这里会立刻变红。
        assertEquals("keyword=Java%E5%9F%BA%E7%A1%80&pageNo=1",
                RequestSignUtils.canonicalRawQuery("keyword=Java%E5%9F%BA%E7%A1%80&pageNo=1"));
        assertEquals("ids=1%2C2%2C3", RequestSignUtils.canonicalRawQuery("ids=1%2C2%2C3"));
        assertEquals("q=a%20b", RequestSignUtils.canonicalRawQuery("q=a%20b"));
    }

    @Test
    @DisplayName("原始查询串：按 & 切开后字典序排序，顺序无关")
    void canonicalRawQueryIsOrderIndependent() {
        assertEquals("a=1&b=2&c=3", RequestSignUtils.canonicalRawQuery("c=3&a=1&b=2"));
        assertEquals("a=1&b=2&c=3", RequestSignUtils.canonicalRawQuery("b=2&c=3&a=1"));
    }

    @Test
    @DisplayName("原始查询串：空串 / null / 空段都被规整掉")
    void canonicalRawQueryHandlesEmpty() {
        assertEquals("", RequestSignUtils.canonicalRawQuery(null));
        assertEquals("", RequestSignUtils.canonicalRawQuery(""));
        // 结尾的 & 与重复的 && 不应该影响签名（否则客户端多打一个 & 就验不过）
        assertEquals("a=1&b=2", RequestSignUtils.canonicalRawQuery("a=1&b=2&"));
        assertEquals("a=1&b=2", RequestSignUtils.canonicalRawQuery("a=1&&b=2"));
    }

    @Test
    @DisplayName("原始查询串：与「先解码再排」的结果确实不同（证明这个重载是必需的）")
    void canonicalRawQueryDiffersFromDecodedVersion() {
        String raw = "keyword=Java%E5%9F%BA%E7%A1%80";
        Map<String, List<String>> decoded = new LinkedHashMap<>();
        decoded.put("keyword", List.of("Java基础"));

        assertEquals("keyword=Java%E5%9F%BA%E7%A1%80", RequestSignUtils.canonicalRawQuery(raw));
        assertEquals("keyword=Java基础", RequestSignUtils.canonicalQuery(decoded));
        // 两者不相等 —— 这正是"服务端用错重载就全量 401"的原因
        assertNotEquals(RequestSignUtils.canonicalRawQuery(raw),
                RequestSignUtils.canonicalQuery(decoded));
    }

    @Test
    @DisplayName("规范串重载：原始串版本与 Map 版本产出的字符串不同")
    void buildCanonicalStringOverloadsDiffer() {
        String fromRaw = RequestSignUtils.buildCanonicalString(
                "GET", "/search/v2/courses/portal", "key=%E4%B8%AD%E6%96%87", "1700000000", "n1");
        Map<String, List<String>> decoded = new LinkedHashMap<>();
        decoded.put("key", List.of("中文"));
        String fromMap = RequestSignUtils.buildCanonicalString(
                "GET", "/search/v2/courses/portal", decoded, "1700000000", "n1");

        assertEquals("GET\n/search/v2/courses/portal\nkey=%E4%B8%AD%E6%96%87\n1700000000\nn1", fromRaw);
        assertNotEquals(fromRaw, fromMap);
    }
}