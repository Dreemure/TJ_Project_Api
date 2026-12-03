package com.tjxt.tjpromotion.Utils;

import cn.hutool.core.text.StrBuilder;

/**
 * 将整数转为 base32 字符的工具，因为是32进制，所以每5个bit位转一次。
 * <p>与老项目 {@code com.tianji.promotion.utils.Base32} 逻辑完全一致（同一张字符表），
 * 否则已经发出去的兑换码会全部解不出来。除 {@code encode(long)/decode(String)} 外，
 * 字节数组版本也一并保留，供将来扩展兑换码长度时使用。</p>
 */
public class Base32 {

    /** 自定义字符表（去掉了容易混淆的字符），换表等于换兑换码算法 */
    private final static String BASE_CHARS = "6CSB7H8DAKXZF3N95RTMVUQG2YE4JWPL";

    private Base32() {
    }

    /**
     * 按 Base32 格式编码输入。
     *
     * @param raw 传入的原始
     * @return 生成或查询得到的base32
     */
    public static String encode(long raw) {
        StrBuilder sb = new StrBuilder();
        while (raw != 0) {
            int i = (int) (raw & 0b11111);
            sb.append(BASE_CHARS.charAt(i));
            raw = raw >>> 5;
        }
        return sb.toString();
    }

    /**
     * 按 Base32 格式解码输入。
     *
     * @param code 业务编码
     * @return 该计算或查询得到的数值
     */
    public static long decode(String code) {
        long r = 0;
        char[] chars = code.toCharArray();
        for (int i = chars.length - 1; i >= 0; i--) {
            long n = BASE_CHARS.indexOf(chars[i]);
            r = r | (n << (5 * i));
        }
        return r;
    }

    /**
     * 按 Base32 格式编码输入。
     *
     * @param raw 传入的原始
     * @return 生成或查询得到的base32
     */
    public static String encode(byte[] raw) {
        StrBuilder sb = new StrBuilder();
        int size = 0;
        int temp = 0;
        for (byte b : raw) {
            if (size == 0) {
                // 取5个bit
                int index = (b >>> 3) & 0b11111;
                sb.append(BASE_CHARS.charAt(index));
                // 还剩下3位
                size = 3;
                temp = b & 0b111;
            } else {
                int index = temp << (5 - size) | (b >>> (3 + size) & ((1 << 5 - size) - 1));
                sb.append(BASE_CHARS.charAt(index));
                int left = 3 + size;
                size = 0;
                if (left >= 5) {
                    index = b >>> (left - 5) & ((1 << 5) - 1);
                    sb.append(BASE_CHARS.charAt(index));
                    left = left - 5;
                }
                if (left == 0) {
                    continue;
                }
                temp = b & ((1 << left) - 1);
                size = left;
            }
        }
        if (size > 0) {
            sb.append(BASE_CHARS.charAt(temp));
        }
        return sb.toString();
    }

    /**
     * 将 Base32 文本解码为字节数组。
     *
     * @param code 业务编码
     * @return 生成或读取的二进制内容
     */
    public static byte[] decode2Byte(String code) {
        char[] chars = code.toCharArray();
        byte[] bytes = new byte[(code.length() * 5) / 8];
        byte tmp = 0;
        byte byteSize = 0;
        int index = 0;
        int i = 0;
        for (char c : chars) {
            byte n = (byte) BASE_CHARS.indexOf(c);
            i++;
            if (byteSize == 0) {
                tmp = n;
                byteSize = 5;
            } else {
                int left = Math.min(8 - byteSize, 5);
                if (i == chars.length) {
                    bytes[index] = (byte) (tmp << left | (n & ((1 << left) - 1)));
                    break;
                }
                tmp = (byte) (tmp << left | (n >>> (5 - left)));
                byteSize += left;
                if (byteSize >= 8) {
                    bytes[index++] = tmp;
                    byteSize = (byte) (5 - left);
                    if (byteSize == 0) {
                        tmp = 0;
                    } else {
                        tmp = (byte) (n & ((1 << byteSize) - 1));
                    }
                }
            }
        }
        return bytes;
    }
}
