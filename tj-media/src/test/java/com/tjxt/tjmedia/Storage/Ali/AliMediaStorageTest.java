package com.tjxt.tjmedia.Storage.Ali;

import com.aliyun.sdk.service.vod20170321.AsyncClient;
import com.aliyun.sdk.service.vod20170321.models.DeleteVideoRequest;
import com.aliyun.sdk.service.vod20170321.models.DeleteVideoResponse;
import com.aliyun.sdk.service.vod20170321.models.GetPlayInfoRequest;
import com.aliyun.sdk.service.vod20170321.models.GetPlayInfoResponse;
import com.aliyun.sdk.service.vod20170321.models.GetPlayInfoResponseBody;
import com.tjxt.tjmedia.Config.AliProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * <p>
 * 阿里云 OSS V2 / VOD V2 适配层的纯逻辑单元测试。
 * </p>
 * <p>
 * 只覆盖不依赖真实云服务的部分：播放签名、上传凭证解码与状态映射。
 * </p>
 */
class AliMediaStorageTest {

    private static final String PLAY_KEY = "HZFlxjPYoOm5AfShupOx";
    private static final String VIDEO_ID = "9f4a1c2b3d4e5f60718293a4b5c6d7e8";
    /**
     * 点播返回的真实播放路径：带鉴权 key 的完整地址
     */
    private static final String PLAY_URL =
            "http://vod.example.com/test/bee21427ca3346848835c1bd786054c5-19bd8528c1d51576cd726cf86471ca0.mp4"
                    + "?auth_key=1234567890-0-0-abcdef";
    /**
     * 参与签名的 URI：不带查询串
     */
    private static final String PLAY_URI =
            "/test/bee21427ca3346848835c1bd786054c5-19bd8528c1d51576cd726cf86471ca0.mp4";
    /**
     * 剥掉鉴权参数后的基础播放地址（完整域名 + 路径）
     */
    private static final String PLAY_BASE_URL =
            "http://vod.example.com/test/bee21427ca3346848835c1bd786054c5-19bd8528c1d51576cd726cf86471ca0.mp4";

    @SuppressWarnings("unchecked")
    private static AliMediaStorage newStorage() throws Exception {
        AliProperties properties = new AliProperties();
        AliProperties.VodProperties vod = new AliProperties.VodProperties();
        vod.setRegionId("cn-shanghai");
        vod.setUrlKey(PLAY_KEY);
        properties.setVod(vod);
        AsyncClient vodClient = AsyncClient.builder()
                .credentialsProvider(com.aliyun.auth.credentials.provider.StaticCredentialProvider.create(
                        com.aliyun.auth.credentials.Credential.builder()
                                .accessKeyId("test-ak")
                                .accessKeySecret("test-sk")
                                .build()))
                .region("cn-shanghai")
                .build();
        AliMediaStorage storage = new AliMediaStorage(vodClient, properties);
        // 预置播放地址缓存，使签名逻辑不依赖真实点播调用
        Field cacheField = AliMediaStorage.class.getDeclaredField("playUrlCache");
        cacheField.setAccessible(true);
        Map<String, String> cache = (Map<String, String>) cacheField.get(storage);
        cache.put(VIDEO_ID, PLAY_URL);
        return storage;
    }

    /** 构造一个带 mock 客户端的实例，用于验证「未命中缓存时回查点播」的路径 */
    private static AliMediaStorage storageWithClient(AsyncClient vodClient, String cachedUrl) throws Exception {
        AliProperties properties = new AliProperties();
        AliProperties.VodProperties vod = new AliProperties.VodProperties();
        vod.setRegionId("cn-shanghai");
        vod.setUrlKey(PLAY_KEY);
        properties.setVod(vod);
        AliMediaStorage storage = new AliMediaStorage(vodClient, properties);
        if (cachedUrl != null) {
            Field cacheField = AliMediaStorage.class.getDeclaredField("playUrlCache");
            cacheField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, String> cache = (Map<String, String>) cacheField.get(storage);
            cache.put(VIDEO_ID, cachedUrl);
        }
        return storage;
    }

    /** 构造一个 mock VOD 客户端，getPlayInfo 返回指定地址 */
    private static AsyncClient mockVodClientWithPlayUrl(String playUrl) {
        AsyncClient client = mock(AsyncClient.class);
        GetPlayInfoResponseBody.PlayInfoList list = GetPlayInfoResponseBody.PlayInfoList.builder()
                .playInfo(List.of(GetPlayInfoResponseBody.PlayInfo.builder()
                        .playURL(playUrl)
                        .format("mp4")
                        .bitrate("800000")
                        .build()))
                .build();
        GetPlayInfoResponseBody body = GetPlayInfoResponseBody.builder()
                .playInfoList(list)
                .requestId("req-1")
                .build();
        GetPlayInfoResponse response = GetPlayInfoResponse.create().toBuilder().body(body).build();
        when(client.getPlayInfo(any(GetPlayInfoRequest.class)))
                .thenReturn(CompletableFuture.completedFuture(response));
        return client;
    }

    @Test
    @DisplayName("getBasePlayUrl 返回的地址必须剥掉会过期的 auth_key")
    void getBasePlayUrl_shouldStripAuthKey() throws Exception {
        AliMediaStorage storage = storageWithClient(mockVodClientWithPlayUrl(PLAY_URL), null);
        String base = storage.getBasePlayUrl(VIDEO_ID);
        assertEquals(PLAY_BASE_URL, base, "基础地址应是完整域名 + 路径，但去掉查询串");
        assertTrue(!base.contains("auth_key="), "基础地址里不能残留 auth_key");
    }

    @Test
    @DisplayName("getBasePlayUrl 命中缓存时不回查点播（一次播放请求只调一次云接口）")
    void getBasePlayUrl_shouldReuseCache() throws Exception {
        AsyncClient client = mockVodClientWithPlayUrl(PLAY_URL);
        AliMediaStorage storage = storageWithClient(client, PLAY_URL);
        assertEquals(PLAY_BASE_URL, storage.getBasePlayUrl(VIDEO_ID));
        verify(client, never()).getPlayInfo(any(GetPlayInfoRequest.class));
    }

    @Test
    @DisplayName("媒资尚未转码完成时 getBasePlayUrl 返回 null 而不是抛异常")
    void getBasePlayUrl_shouldReturnNullWhenNotReady() throws Exception {
        AsyncClient client = mock(AsyncClient.class);
        // 没有可播放流：playInfoList 为空
        GetPlayInfoResponseBody emptyBody = GetPlayInfoResponseBody.builder()
                .playInfoList(GetPlayInfoResponseBody.PlayInfoList.builder().playInfo(List.of()).build())
                .build();
        when(client.getPlayInfo(any(GetPlayInfoRequest.class)))
                .thenReturn(CompletableFuture.completedFuture(
                        GetPlayInfoResponse.create().toBuilder().body(emptyBody).build()));
        AliMediaStorage storage = storageWithClient(client, null);
        assertEquals(null, storage.getBasePlayUrl(VIDEO_ID));
    }

    @Test
    @DisplayName("播放签名使用点播返回的真实播放路径，符合鉴权方式A的 auth_key 格式")
    void getPlaySignature_shouldFollowTypeARule() throws Exception {
        AliMediaStorage storage = newStorage();
        String signature = storage.getPlaySignature(VIDEO_ID, null, null);
        assertNotNull(signature);
        assertTrue(signature.startsWith("auth_key="), "签名必须以 auth_key= 开头，实际为：" + signature);

        Matcher matcher = Pattern.compile("^auth_key=(\\d+)-(\\d+)-(\\d+)-([0-9a-f]{32})$").matcher(signature);
        assertTrue(matcher.matches(), "签名格式不符合 timestamp-rand-uid-md5hash，实际为：" + signature);

        long timestamp = Long.parseLong(matcher.group(1));
        String rand = matcher.group(2);
        String uid = matcher.group(3);
        String hash = matcher.group(4);
        assertEquals("0", uid, "URL 鉴权方式A中 uid 暂未使用，应固定为 0");

        // 反推 sstring：URI-timestamp-rand-uid-PrivateKey，URI 为不含查询串的真实播放路径
        String expected = md5(PLAY_URI + "-" + timestamp + "-" + rand + "-" + uid + "-" + PLAY_KEY);
        assertEquals(expected, hash, "md5hash 必须由真实播放路径参与计算，而不是本地拼接的路径");
    }

    @Test
    @DisplayName("试看签名：md5hash 末尾追加 previewTime，URL 追加 &end=<秒>")
    void getPlaySignature_shouldFollowPreviewRule() throws Exception {
        AliMediaStorage storage = newStorage();
        // 入参单位为分钟：5 分钟 = 300 秒
        String signature = storage.getPlaySignature(VIDEO_ID, null, 5);
        assertTrue(signature.contains("&end=300"),
                "试看地址应追加 &end=300，实际为：" + signature);

        Matcher matcher = Pattern.compile("^auth_key=(\\d+)-(\\d+)-(\\d+)-([0-9a-f]{32})&end=(\\d+)$")
                .matcher(signature);
        assertTrue(matcher.matches(), "试看签名格式不符合预期，实际为：" + signature);

        long timestamp = Long.parseLong(matcher.group(1));
        String rand = matcher.group(2);
        String uid = matcher.group(3);
        String hash = matcher.group(4);
        String end = matcher.group(5);
        assertEquals("300", end);

        // 官方规则：MD5(uri-timestamp-rand-uid-PrivateKey-previewTime)
        String expected = md5(PLAY_URI + "-" + timestamp + "-" + rand + "-" + uid + "-" + PLAY_KEY + "-" + end);
        assertEquals(expected, hash, "试看地址的 md5hash 必须把 previewTime 计入签名串");

        // 试看签名与完整签名必须不同
        String full = storage.getPlaySignature(VIDEO_ID, null, null);
        assertTrue(!full.contains("&end="), "不传试看时长时不应出现 &end=，实际为：" + full);
    }

    @Test
    @DisplayName("播放密钥为空时快速失败，避免生成无效签名")
    void getPlaySignature_shouldFailFastWithoutPlayKey() throws Exception {
        AliProperties properties = new AliProperties();
        AliProperties.VodProperties vod = new AliProperties.VodProperties();
        vod.setRegionId("cn-shanghai");
        properties.setVod(vod);
        AliMediaStorage storage = new AliMediaStorage(null, properties);
        assertThrows(RuntimeException.class, () -> storage.getPlaySignature(VIDEO_ID, null, null));
    }

    @Test
    @DisplayName("签名 URI 取真实播放路径：去掉协议、域名、端口与查询串")
    void uriPathOf_shouldStripEverythingButPath() throws Exception {
        AliMediaStorage storage = newStorage();
        Method method = AliMediaStorage.class.getDeclaredMethod("uriPathOf", String.class);
        method.setAccessible(true);
        assertEquals(PLAY_URI, method.invoke(storage, PLAY_URL));
        // 已带鉴权参数、无路径、非法地址等边界
        assertEquals(PLAY_URI, method.invoke(storage, PLAY_URL + "&end=300"));
        assertEquals("/a.mp4", method.invoke(storage, "https://vod.example.com:8080/a.mp4"));
        assertEquals(null, method.invoke(storage, "not a url"));
        assertEquals(null, method.invoke(storage, "  "));
    }

    @Test
    @DisplayName("多路播放流优先选 mp4，其次选码率最高的")
    void selectPlayInfo_shouldPreferMp4ThenHighestBitrate() throws Exception {
        AliMediaStorage storage = newStorage();
        Method method = AliMediaStorage.class.getDeclaredMethod("selectPlayInfo", List.class);
        method.setAccessible(true);

        var hlsHigh = playInfo("http://d/a.m3u8", "m3u8", "900000");
        var mp4Low = playInfo("http://d/a.mp4", "mp4", "100000");
        var mp4High = playInfo("http://d/a-hd.mp4", "mp4", "800000");
        var blankUrl = playInfo("  ", "mp4", "999999");

        // mp4 优先，即使 m3u8 码率更高
        assertEquals("http://d/a.mp4", playUrlOf(method.invoke(storage, List.of(hlsHigh, mp4Low))));
        // 同为 mp4 时取码率最高，且忽略空地址
        assertEquals("http://d/a-hd.mp4",
                playUrlOf(method.invoke(storage, List.of(mp4Low, blankUrl, mp4High))));
        // 没有 mp4 时退回码率最高的 m3u8
        assertEquals("http://d/a.m3u8", playUrlOf(method.invoke(storage, List.of(hlsHigh))));
        // 空集合与 null 都返回 null
        assertEquals(null, method.invoke(storage, List.of()));
        assertEquals(null, method.invoke(storage, new Object[]{null}));
    }

    @Test
    @DisplayName("批量删除按点播上限 20 个一批切分，单批不超过 20 个视频 ID")
    void deleteFiles_shouldChunkByTwenty() throws Exception {
        AsyncClient vodClient = mock(AsyncClient.class);
        when(vodClient.deleteVideo(any(DeleteVideoRequest.class)))
                .thenReturn(CompletableFuture.completedFuture(DeleteVideoResponse.create()));

        AliMediaStorage storage = new AliMediaStorage(vodClient, new AliProperties());

        // 45 个 id：应为 20 + 20 + 5 三批
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 45; i++) {
            ids.add("video-" + i);
        }
        storage.deleteFiles(ids);

        ArgumentCaptor<DeleteVideoRequest> captor = ArgumentCaptor.forClass(DeleteVideoRequest.class);
        verify(vodClient, times(3)).deleteVideo(captor.capture());
        List<DeleteVideoRequest> requests = captor.getAllValues();

        assertEquals("20", countOf(requests.get(0)));
        assertEquals("20", countOf(requests.get(1)));
        assertEquals("5", countOf(requests.get(2)));
        // 首批应包含第一个 id，末批应包含最后一个 id，顺序不能乱
        assertTrue(requests.get(0).getVideoIds().startsWith("video-0,"));
        assertTrue(requests.get(2).getVideoIds().endsWith("video-44"));

        // 正好 20 个时只调一次
        reset(vodClient);
        when(vodClient.deleteVideo(any(DeleteVideoRequest.class)))
                .thenReturn(CompletableFuture.completedFuture(DeleteVideoResponse.create()));
        storage.deleteFiles(ids.subList(0, 20));
        verify(vodClient, times(1)).deleteVideo(any(DeleteVideoRequest.class));

        // 空集合与全空白不应发起任何请求
        reset(vodClient);
        storage.deleteFiles(List.of());
        storage.deleteFiles(java.util.Arrays.asList("  ", null));
        verify(vodClient, never()).deleteVideo(any(DeleteVideoRequest.class));
    }

    private static String countOf(DeleteVideoRequest request) {
        return String.valueOf(request.getVideoIds().split(",").length);
    }

    private static Object playInfo(String playUrl, String format, String bitrate) throws Exception {
        Class<?> clazz = Class.forName(
                "com.aliyun.sdk.service.vod20170321.models.GetPlayInfoResponseBody$PlayInfo");
        Method builderMethod = clazz.getMethod("builder");
        Object builder = builderMethod.invoke(null);
        builder.getClass().getMethod("playURL", String.class).invoke(builder, playUrl);
        builder.getClass().getMethod("format", String.class).invoke(builder, format);
        builder.getClass().getMethod("bitrate", String.class).invoke(builder, bitrate);
        return builder.getClass().getMethod("build").invoke(builder);
    }

    private static String playUrlOf(Object playInfo) throws Exception {
        if (playInfo == null) {
            return null;
        }
        return (String) playInfo.getClass().getMethod("getPlayURL").invoke(playInfo);
    }

    @Test
    @DisplayName("上传凭证 Base64 解码后可取出 Endpoint/Bucket/FileName 与临时密钥")
    void decodeUploadCredentials() throws Exception {
        AliMediaStorage storage = newStorage();
        Method decode = AliMediaStorage.class
                .getDeclaredMethod("decodeBase64Json", String.class, String.class);
        decode.setAccessible(true);

        String addressJson = """
                {"Endpoint":"oss-cn-shanghai.aliyuncs.com","Bucket":"vod-bucket","FileName":"vod/abc.mp4"}
                """;
        Object address = decode.invoke(storage, base64(addressJson),
                "点播上传地址解析失败");
        Method text = AliMediaStorage.class.getDeclaredMethod("text", com.fasterxml.jackson.databind.JsonNode.class, String.class);
        text.setAccessible(true);
        assertEquals("oss-cn-shanghai.aliyuncs.com", text.invoke(storage, address, "Endpoint"));
        assertEquals("vod-bucket", text.invoke(storage, address, "Bucket"));
        assertEquals("vod/abc.mp4", text.invoke(storage, address, "FileName"));

        String authJson = """
                {"AccessKeyId":"STS.ak","AccessKeySecret":"sk","SecurityToken":"token","Expiration":"3000"}
                """;
        Object auth = decode.invoke(storage, base64(authJson), "点播上传凭证解析失败");
        assertEquals("STS.ak", text.invoke(storage, auth, "AccessKeyId"));
        assertEquals("token", text.invoke(storage, auth, "SecurityToken"));
    }

    @Test
    @DisplayName("点播媒资状态映射到本地文件状态")
    void toFileStatus_shouldMapVodStatus() throws Exception {
        AliMediaStorage storage = newStorage();
        Method method = AliMediaStorage.class.getDeclaredMethod("toFileStatus", String.class);
        method.setAccessible(true);
        assertEquals("PROCESSED", String.valueOf(method.invoke(storage, "Normal")));
        assertEquals("UPLOADED", String.valueOf(method.invoke(storage, "Transcoding")));
        assertEquals("UPLOADED", String.valueOf(method.invoke(storage, "Uploading")));
    }

    @Test
    @DisplayName("上传地址缺失时抛出明确的参数异常")
    void decodeUploadCredentials_shouldRejectBlank() throws Exception {
        AliMediaStorage storage = newStorage();
        Method decode = AliMediaStorage.class
                .getDeclaredMethod("decodeBase64Json", String.class, String.class);
        decode.setAccessible(true);
        try {
            decode.invoke(storage, "  ", "点播上传地址解析失败");
            throw new AssertionError("空的上传地址应当抛出异常");
        } catch (java.lang.reflect.InvocationTargetException e) {
            assertTrue(e.getCause() instanceof com.tjxt.tjcommon.Exceptions.BadRequestException,
                    "应抛出 BadRequestException，实际为：" + e.getCause());
        }
    }

    private static String base64(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String md5(String text) {
        try {
            byte[] bytes = MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
