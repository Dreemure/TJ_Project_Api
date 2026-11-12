package com.tjxt.tjmedia.Utils;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <p>
 * 播放地址拼接与鉴权参数剥离的契约测试。
 * </p>
 * <p>
 * 这些断言固化「入库地址不带签名」与「下发地址只带一个 auth_key」两条约定，
 * 改动即破坏线上协议，必须让这里一起改。
 * </p>
 */
@DisplayName("播放地址工具")
class PlayUrlUtilsTest {

    private static final String BASE =
            "http://example.aliyundoc.com/test/bee21427ca33-19bd8528c1d5.mp4";
    private static final String SIGNATURE = "auth_key=1730000000-123456-0-0e9048c8c7de46b6015618f42de7f1a2";

    @Test
    @DisplayName("剥离 auth_key，其余参数保留")
    void stripExpiringAuth_shouldRemoveAuthKeyOnly() {
        assertEquals(BASE, PlayUrlUtils.stripExpiringAuth(BASE + "?auth_key=1-2-3-abc"));
        assertEquals(BASE, PlayUrlUtils.stripExpiringAuth(BASE + "?auth_key=1-2-3-abc&end=300"));
        // auth_key 不在末尾、还有其他业务参数时
        assertEquals(BASE + "?foo=bar",
                PlayUrlUtils.stripExpiringAuth(BASE + "?auth_key=1-2-3-abc&foo=bar"));
        assertEquals(BASE + "?foo=bar",
                PlayUrlUtils.stripExpiringAuth(BASE + "?foo=bar&auth_key=1-2-3-abc"));
        // 没有查询串 / 空值
        assertEquals(BASE, PlayUrlUtils.stripExpiringAuth(BASE));
        assertEquals(BASE, PlayUrlUtils.stripExpiringAuth(BASE + "?"));
        assertNull(PlayUrlUtils.stripExpiringAuth(null));
        assertEquals("", PlayUrlUtils.stripExpiringAuth(""));
    }

    @Test
    @DisplayName("拼接完整地址：基础地址 + 签名，结果里只有一个 auth_key")
    void buildPlayableUrl_shouldProduceSingleAuthKey() {
        String url = PlayUrlUtils.buildPlayableUrl(BASE, SIGNATURE);
        assertEquals(BASE + "?" + SIGNATURE, url);
        assertEquals(1, countOf(url, "auth_key="), "结果里只能出现一个 auth_key");

        // 即使基础地址自带旧签名，也必须先剥掉
        String withOld = BASE + "?auth_key=old-old-old-deadbeef";
        String rebuilt = PlayUrlUtils.buildPlayableUrl(withOld, SIGNATURE);
        assertEquals(BASE + "?" + SIGNATURE, rebuilt);
        assertEquals(1, countOf(rebuilt, "auth_key="), "旧签名必须被剥掉，不能出现两个 auth_key");

        // 基础地址带业务参数时用 & 连接
        assertEquals(BASE + "?foo=bar&" + SIGNATURE,
                PlayUrlUtils.buildPlayableUrl(BASE + "?foo=bar", SIGNATURE));
    }

    @Test
    @DisplayName("试看签名（含 end）也能正确拼接")
    void buildPlayableUrl_shouldSupportPreviewSignature() {
        String previewSig = SIGNATURE + "&end=300";
        String url = PlayUrlUtils.buildPlayableUrl(BASE, previewSig);
        assertEquals(BASE + "?" + previewSig, url);
        assertTrue(url.endsWith("&end=300"));
        assertEquals(1, countOf(url, "auth_key="));
    }

    @Test
    @DisplayName("基础地址为空/签名为空时的边界处理")
    void buildPlayableUrl_shouldHandleEdges() {
        assertNull(PlayUrlUtils.buildPlayableUrl(null, SIGNATURE));
        assertNull(PlayUrlUtils.buildPlayableUrl("", SIGNATURE));
        // 没有签名就返回干净的基础地址
        assertEquals(BASE, PlayUrlUtils.buildPlayableUrl(BASE, null));
        assertEquals(BASE, PlayUrlUtils.buildPlayableUrl(BASE, "  "));
        // 签名串带前导 ? 也能处理
        assertEquals(BASE + "?" + SIGNATURE,
                PlayUrlUtils.buildPlayableUrl(BASE, "?" + SIGNATURE));
    }

    @Test
    @DisplayName("取鉴权用路径：去掉协议/域名/端口/查询串")
    void pathOf_shouldReturnRequestPath() {
        assertEquals("/test/bee21427ca33-19bd8528c1d5.mp4",
                PlayUrlUtils.pathOf("http://example.aliyundoc.com/test/bee21427ca33-19bd8528c1d5.mp4?auth_key=x"));
        assertEquals("/a.mp4", PlayUrlUtils.pathOf("https://d.com:8080/a.mp4"));
        assertEquals("/a.mp4", PlayUrlUtils.pathOf("https://d.com/a.mp4"));
        // 边界
        assertNull(PlayUrlUtils.pathOf("not a url"));
        assertNull(PlayUrlUtils.pathOf(""));
        assertNull(PlayUrlUtils.pathOf(null));
        assertNull(PlayUrlUtils.pathOf("https://d.com"));
    }

    private static int countOf(String text, String needle) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }
}
