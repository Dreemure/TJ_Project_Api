package com.tjxt.tjmedia.Utils;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * <p>
 * 点播播放地址工具：拼装可播放地址、剥离会过期的鉴权参数。
 * </p>
 * <p>
 * 背景：点播返回的播放地址在域名开启 URL 鉴权时会自带 {@code auth_key}（示例见阿里云
 * <a href="https://developer.aliyun.com/ask/628815">auth_key 说明</a>），该签名<b>会过期</b>。
 * 因此：
 * <ul>
 *     <li>入库的 media_url 必须剥掉鉴权参数，否则等于存了一个定时炸弹；</li>
 *     <li>返回给前端前再用服务端自己算的签名拼一次，且必须先剥旧的，避免出现两个 auth_key。</li>
 * </ul>
 * 这里的逻辑都是纯字符串运算，便于单元测试。
 * </p>
 */
public final class PlayUrlUtils {

    /** 鉴权参数名（URL 鉴权方式 A） */
    public static final String AUTH_KEY_PARAM = "auth_key";
    /** 试看时长参数名（与鉴权方式 A 的试看拼接规则配套） */
    public static final String PREVIEW_END_PARAM = "end";

    private PlayUrlUtils() {
    }

    /**
     * 剥掉播放地址上会过期的鉴权参数（{@code auth_key}），返回稳定的基础地址。
     * <p>只去掉查询串里的 auth_key，其余参数保留；auth_key 是最后一个参数时连 {@code ?} 一起去掉。</p>
     *
     * @param url 点播返回的原始播放地址，可为空
     * @return 不含 auth_key 的地址；入参为空时原样返回
     */
    public static String stripExpiringAuth(String url) {
        if (url == null || url.isEmpty()) {
            return url;
        }
        int q = url.indexOf('?');
        if (q < 0) {
            return url;
        }
        String base = url.substring(0, q);
        String[] params = url.substring(q + 1).split("&", -1);
        StringBuilder kept = new StringBuilder();
        for (String param : params) {
            if (param.isEmpty()) {
                continue;
            }
            int eq = param.indexOf('=');
            String name = eq < 0 ? param : param.substring(0, eq);
            if (AUTH_KEY_PARAM.equalsIgnoreCase(name)) {
                continue;
            }
            // auth_key 指向的试看时长参数一并去掉：它只在原签名有效期内有意义
            if (PREVIEW_END_PARAM.equalsIgnoreCase(name)) {
                continue;
            }
            if (kept.length() > 0) {
                kept.append('&');
            }
            kept.append(param);
        }
        return kept.length() == 0 ? base : base + "?" + kept;
    }

    /**
     * 拼装可直接播放的完整地址：基础地址 + 服务端新算的鉴权参数。
     * <p>会先剥离基础地址上已有的鉴权参数，确保结果里只出现一个 auth_key。</p>
     *
     * @param baseUrl   不含鉴权参数的播放地址（会被再剥一次，容错传入带签名的地址）
     * @param signature 形如 {@code auth_key=xxx} 或 {@code auth_key=xxx&end=300} 的鉴权串
     * @return 完整可播放地址；基础地址为空时返回 null
     */
    public static String buildPlayableUrl(String baseUrl, String signature) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return null;
        }
        String base = stripExpiringAuth(baseUrl.trim());
        if (signature == null || signature.isBlank()) {
            return base;
        }
        String auth = signature.trim();
        // 统一按查询串拼接：签名串本身可能自带多个参数（如 end）
        auth = auth.startsWith("?") ? auth.substring(1) : auth;
        if (auth.isEmpty()) {
            return base;
        }
        return base + (base.contains("?") ? "&" : "?") + auth;
    }

    /**
     * 取播放地址的请求路径（不含协议、域名、端口与查询串），用于 URL 鉴权的 URI 部分。
     * <p>示例：{@code http://d.com/a/b.mp4?auth_key=x} → {@code /a/b.mp4}</p>
     *
     * @param url 播放地址
     * @return 以 / 开头的路径；解析失败或没有路径时返回 null
     */
    public static String pathOf(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            String path = new URI(url.trim()).getPath();
            if (path == null || path.isEmpty()) {
                return null;
            }
            return path.startsWith("/") ? path : "/" + path;
        } catch (URISyntaxException e) {
            return null;
        }
    }
}
