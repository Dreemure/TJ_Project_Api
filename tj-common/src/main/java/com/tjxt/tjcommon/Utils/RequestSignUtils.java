package com.tjxt.tjcommon.Utils;

import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.Signature;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 请求签名的纯计算工具，不负责密钥查询或防重放存储。
 * <p>协议传输 P1363，调用 JDK 验签前转换为 DER；保留整数符号与前导零处理。
 * <p>协议详见 docs/security/request-signing.md。
 */
public final class RequestSignUtils {

    /** P-256 的 r/s 各 32 字节 */
    private static final int P256_COORDINATE_LENGTH = 32;

    /** P1363 签名总长 = 32 + 32 */
    public static final int P1363_SIGNATURE_LENGTH = P256_COORDINATE_LENGTH * 2;

    private static final String SIGN_ALGORITHM = "SHA256withECDSA";


    private RequestSignUtils() {
    }

    // ==================== 规范字符串 ====================

    /**
     * 构造待签名的规范字符串（**DPoP 风格，不签请求体**）。
     *
     * <p>格式（字段间用单个 LF，末尾不加换行）：
     * <pre>
     * METHOD \n PATH \n QUERY \n TIMESTAMP \n NONCE
     * </pre>
     *
     * @param method         HTTP 方法（内部统一转大写）
     * @param path           请求路径，**不含**查询串，且是经过网关的原始路径（不解码）
     * @param queryParams    查询参数（会被规范化排序）
     * @param timestamp      Unix 秒级时间戳字符串
     * @param nonce          一次性随机串
     * @return 生成或查询得到的canonicalstring文本
     */
    public static String buildCanonicalString(String method,
                                              String path,
                                              Map<String, List<String>> queryParams,
                                              String timestamp,
                                              String nonce) {
        return String.join("\n",
                method == null ? "" : method.toUpperCase(),
                path == null ? "" : path,
                canonicalQuery(queryParams),
                timestamp == null ? "" : timestamp,
                nonce == null ? "" : nonce);
    }

    /**
     * 拼装规范字符串（**原始查询串**版本）。
     *
     * <p>⚠️ HTTP 验签请用这个重载，不要用上面收 {@code Map} 的那个 ——
     * 客户端签的是"它实际发出去的编码形态"，而 {@code getQueryParams()} 拿到的是解码值。
     * 完整理由见 {@link #canonicalRawQuery(String)}。</p>
     *
     * @param rawQuery 原始查询串（不含前导 {@code ?}；可为 null）
     * @param method 传入的方法
     * @param path 传入的路径
     * @param timestamp 参与请求签名的时间戳
     * @param nonce 客户端为此请求生成的随机值
     * @return 生成或查询得到的canonicalstring文本
     */
    public static String buildCanonicalString(String method,
                                              String path,
                                              String rawQuery,
                                              String timestamp,
                                              String nonce) {
        return String.join("\n",
                method == null ? "" : method.toUpperCase(),
                path == null ? "" : path,
                canonicalRawQuery(rawQuery),
                timestamp == null ? "" : timestamp,
                nonce == null ? "" : nonce);
    }

    /**
     * 按原始查询串排序，不进行 URL 解码。
     * <p>验签应传 getRawQuery()，避免中文、逗号等编码变化造成签名不一致。
     *
     * @param rawQuery 原始查询串（不含前导 {@code ?}；可为 null）
     * @return 生成或查询得到的canonical原始查询文本
     */
    public static String canonicalRawQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return "";
        }
        List<String> pairs = new ArrayList<>();
        for (String pair : rawQuery.split("&")) {
            // 跳过空段：`?a=1&&b=2` 与结尾的 `&` 都不应该影响签名
            if (!pair.isEmpty()) {
                pairs.add(pair);
            }
        }
        if (pairs.isEmpty()) {
            return "";
        }
        // 与浏览器侧 `pairs.sort()` 一致：对完整的 "key=value" 做字典序排序。
        // `String.compareTo` 与 JS 的默认字符串排序同为 UTF-16 码元序。
        pairs.sort(String::compareTo);
        return String.join("&", pairs);
    }

    /**
     * 查询串规范化：按 key 字典序升序，同名 key 按 value 升序，`key=value` 用 `&` 连接。
     *
     * <p>不做这一步的话 {@code ?a=1&b=2} 与 {@code ?b=2&a=1} 会算出不同签名 ——
     * 同一请求在不同客户端/代理下签名不一致，表现为"偶发验签失败"，极难排查。</p>
     *
     * <p>返回值**不含**前导 `?`；无参数时返回空串。</p>
     *
     * <p>⚠️ <b>验签路径不要用这个方法</b>（它收的是**已解码**的 Map，与客户端口径不同）。
     * 它保留下来是给"已经拿到解码后参数"的调用方用的；HTTP 验签请用
     * {@link #canonicalRawQuery(String)}。详见那个方法的说明。</p>
     * @param queryParams 传入的查询params
     * @return 生成或查询得到的canonical查询文本
     */
    public static String canonicalQuery(Map<String, List<String>> queryParams) {
        if (queryParams == null || queryParams.isEmpty()) {
            return "";
        }
        List<String> pairs = new ArrayList<>();
        queryParams.forEach((key, values) -> {
            if (key == null) {
                return;
            }
            if (values == null || values.isEmpty()) {
                // 只有 key 没有 value（如 `?debug`）也要参与签名，否则可被偷偷增删
                pairs.add(key);
                return;
            }
            for (String value : values) {
                pairs.add(key + "=" + (value == null ? "" : value));
            }
        });

        // 先按 key 排；key 相同再按 value 排。直接对拼好的 "key=value" 排序即可
        // —— 因为 "=" (0x3D) 小于所有字母数字，字典序结果与"先 key 再 value"一致。
        pairs.sort(String::compareTo);
        return String.join("&", pairs);
    }

    // ==================== 验签 ====================

    /**
     * 用 P1363 签名验签。
     *
     * @param publicKey  验签公钥
     * @param canonical  规范字符串（UTF-8 编码后参与签名）
     * @param p1363Bytes P1363 编码的签名（64 字节）
     * @return 验签是否通过
     */
    public static boolean verifyP1363(PublicKey publicKey, String canonical, byte[] p1363Bytes) {
        if (publicKey == null || canonical == null || p1363Bytes == null) {
            return false;
        }
        if (p1363Bytes.length != P1363_SIGNATURE_LENGTH) {
            // 长度不对说明编码不是 P1363（可能是 DER、可能是 Base64 没解对）
            return false;
        }
        try {
            byte[] der = p1363ToDer(p1363Bytes);
            Signature signature = Signature.getInstance(SIGN_ALGORITHM);
            signature.initVerify(publicKey);
            signature.update(canonical.getBytes(StandardCharsets.UTF_8));
            return signature.verify(der);
        } catch (Exception e) {
            // 验签失败不需要抛异常给调用方 —— 它就是"验签不通过"
            return false;
        }
    }

    // ==================== P1363 ↔ DER ====================

    /**
     * P1363（r‖s，各 32 字节，**无符号大端**）→ DER。
     *
     * <p>转换规则：去掉每个数的前导零、若最高位为 1 则补一个 {@code 0x00}
     * （DER 的 INTEGER 是有符号的），最后包成 {@code SEQUENCE}。</p>
     * @param p1363 需要转换的 IEEE P1363 编码签名
     * @return 生成或读取的二进制内容
     */
    public static byte[] p1363ToDer(byte[] p1363) {
        if (p1363 == null || p1363.length != P1363_SIGNATURE_LENGTH) {
            throw new IllegalArgumentException("P1363 签名长度必须是 " + P1363_SIGNATURE_LENGTH + " 字节");
        }
        byte[] r = new byte[P256_COORDINATE_LENGTH];
        byte[] s = new byte[P256_COORDINATE_LENGTH];
        System.arraycopy(p1363, 0, r, 0, P256_COORDINATE_LENGTH);
        System.arraycopy(p1363, P256_COORDINATE_LENGTH, s, 0, P256_COORDINATE_LENGTH);

        byte[] rEncoded = toDerInteger(r);
        byte[] sEncoded = toDerInteger(s);

        int contentLength = rEncoded.length + sEncoded.length;
        // SEQUENCE 头：0x30 + 长度。长度 < 128 时用单字节
        byte[] der = new byte[2 + contentLength];
        der[0] = 0x30;
        der[1] = (byte) contentLength;
        System.arraycopy(rEncoded, 0, der, 2, rEncoded.length);
        System.arraycopy(sEncoded, 0, der, 2 + rEncoded.length, sEncoded.length);
        return der;
    }

    /** 无符号大端字节 → DER INTEGER（去掉前导零；最高位为 1 时补 0x00） */
    private static byte[] toDerInteger(byte[] unsigned) {
        int offset = 0;
        while (offset < unsigned.length - 1 && unsigned[offset] == 0) {
            offset++;
        }
        int length = unsigned.length - offset;
        // 最高位为 1 时要补一个 0x00，否则 DER 会把它当负数
        boolean needPad = (unsigned[offset] & 0x80) != 0;

        byte[] result = new byte[2 + length + (needPad ? 1 : 0)];
        result[0] = 0x02;
        result[1] = (byte) (length + (needPad ? 1 : 0));
        int pos = 2;
        if (needPad) {
            result[pos++] = 0x00;
        }
        System.arraycopy(unsigned, offset, result, pos, length);
        return result;
    }

    /**
     * DER → P1363。
     *
     * <p>主要用于**测试**与"服务端也需要产出 P1363"的场景（例如给客户端返回签名）。
     * 解析时按长度字段逐个取 INTEGER，**不要用固定偏移** ——
     * r/s 的长度会因前导零/补零而在 32~33 字节之间变化。</p>
     * @param der 需要转码的 DER 编码签名
     * @return 生成或读取的二进制内容
     */
    public static byte[] derToP1363(byte[] der) {
        if (der == null || der.length < 8 || der[0] != 0x30) {
            throw new IllegalArgumentException("不是合法的 DER 签名");
        }
        int index = 2;
        // 长度可能用长格式（>127），这里只处理 P-256 会出现的短格式
        if ((der[1] & 0x80) != 0) {
            int lengthBytes = der[1] & 0x7F;
            index = 2 + lengthBytes;
        }

        byte[] p1363 = new byte[P1363_SIGNATURE_LENGTH];
        index = readDerIntegerInto(der, index, p1363, 0);
        readDerIntegerInto(der, index, p1363, P256_COORDINATE_LENGTH);
        return p1363;
    }

    /**
     * 从 DER 中读一个 INTEGER，右对齐写入目标数组（**左补零**到 32 字节）。
     *
     * @return 下一个 INTEGER 的起始偏移
     */
    private static int readDerIntegerInto(byte[] der, int index, byte[] target, int targetOffset) {
        if (der[index] != 0x02) {
            throw new IllegalArgumentException("DER 中期望 INTEGER 标记（0x02）");
        }
        int length = der[index + 1] & 0xFF;
        int valueStart = index + 2;
        // 跳过 DER 为保持正数而补的前导 0x00
        while (length > 1 && der[valueStart] == 0x00) {
            valueStart++;
            length--;
        }
        if (length > P256_COORDINATE_LENGTH) {
            throw new IllegalArgumentException("DER 中的整数超过 32 字节，不是 P-256 签名");
        }
        // 右对齐 + 左补零：长度不足 32 时前面留 0
        System.arraycopy(der, valueStart, target, targetOffset + (P256_COORDINATE_LENGTH - length), length);
        return index + 2 + (der[index + 1] & 0xFF);
    }
}
