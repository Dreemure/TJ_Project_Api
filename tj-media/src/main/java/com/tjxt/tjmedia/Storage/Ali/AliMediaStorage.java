package com.tjxt.tjmedia.Storage.Ali;

import com.aliyun.sdk.service.oss2.OSSClient;
import com.aliyun.sdk.service.oss2.credentials.StaticCredentialsProvider;
import com.aliyun.sdk.service.oss2.models.PutObjectRequest;
import com.aliyun.sdk.service.oss2.signer.SignerV1;
import com.aliyun.sdk.service.oss2.transport.BinaryData;
import com.aliyun.sdk.service.vod20170321.AsyncClient;
import com.aliyun.sdk.service.vod20170321.models.*;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjcommon.Exceptions.CommonException;
import com.tjxt.tjcommon.Utils.AssertUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjmedia.Config.AliProperties;
import com.tjxt.tjmedia.Entity.Media;
import com.tjxt.tjmedia.Enums.FileStatus;
import com.tjxt.tjmedia.Storage.IMediaStorage;
import com.tjxt.tjmedia.Storage.MediaUploadResult;
import com.tjxt.tjmedia.Utils.PlayUrlUtils;
import lombok.extern.slf4j.Slf4j;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static com.tjxt.tjmedia.Enums.FileErrorInfo.Msg.*;

/**
 * <p>
 * 阿里云视频点播（VOD）媒资存储实现。
 * </p>
 * <p>
 * 全程使用阿里云 V2 版 SDK：
 * <ul>
 *     <li>点播能力：{@code com.aliyun:alibabacloud-vod20170321}（异步客户端）</li>
 *     <li>上传能力：{@code com.aliyun:alibabacloud-oss-v2}（使用 VOD 返回的临时凭证分片上传）</li>
 * </ul>
 * 对外暴露的能力与 {@link IMediaStorage} 完全一致，服务层、接口层无需任何改动。
 * </p>
 */
@Slf4j
public class AliMediaStorage implements IMediaStorage {

    private final AsyncClient vodClient;
    private final AliProperties properties;
    // 原实现（Jackson）：private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * videoId → 点播返回的完整播放地址（可能自带 auth_key）。
     * <p>同时服务于「播放签名取 URI 路径」与「下发基础播放地址」两个用途，
     * 这样一次播放请求最多只回查点播一次。</p>
     */
    private final Map<String, String> playUrlCache = new ConcurrentHashMap<>();

    /**
     * VOD 标题/文件名长度上限
     */
    private static final int VOD_FILE_NAME_MAX_LENGTH = 128;
    /**
     * 播放路径缓存的容量上限
     */
    private static final int PLAY_URI_CACHE_MAX_SIZE = 1000;
    /**
     * 点播 DeleteVideo 单次请求支持的视频 ID 数量上限
     */
    private static final int VOD_DELETE_BATCH_SIZE = 20;
    /**
     * VOD 文件名非法字符
     */
    private static final String VOD_FILE_NAME_ILLEGAL_CHARS = "\\/:*?\"<>|";
    /**
     * VOD 接口超时时间，单位秒
     */
    private static final long VOD_TIMEOUT_SECONDS = 30;
    /**
     * VOD 媒资状态：正常（转码结束）
     */
    private static final String VOD_STATUS_NORMAL = "Normal";
    /**
     * VOD 媒资状态：转码中
     */
    private static final String VOD_STATUS_TRANSCODING = "Transcoding";

    /**
     * 初始化阿里云媒资存储所需的依赖与配置。
     *
     * @param vodClient 用于访问异步的依赖
     * @param properties 可绑定的组件配置
     */
    public AliMediaStorage(AsyncClient vodClient, AliProperties properties) {
        this.vodClient = vodClient;
        this.properties = properties;
    }

    /* ==================== 上传/播放授权签名 ==================== */

    @Override
    public String getUploadSignature() {
        AliProperties.VodProperties vod = properties.getVod();
        String filename = "upload-" + Instant.now().toEpochMilli() + ".mp4";
        CreateUploadVideoResponse response = createUploadVideo(filename, null, vod.getWorkflowId());
        String videoId = response.getBody().getVideoId();
        log.info("获取点播上传授权成功，videoId={}", videoId);
        // 与腾讯云实现语义保持一致：返回本次上传唯一标识（fileId）
        return videoId;
    }

    @Override
    public String getPlaySignature(String fieldId, Long userId, Integer freeExpire) {
        String playKey = properties.getVod().getUrlKey();
        AssertUtils.isNotBlank(playKey, PLAY_KEY_IS_NULL);
        AssertUtils.isNotBlank(fieldId, FILE_KEY_IS_NULL);

        long timestamp = System.currentTimeMillis() / 1000;
        String rand = String.valueOf(ThreadLocalRandom.current().nextInt(0, Integer.MAX_VALUE));
        // 鉴权方式 A：uid 暂未使用，固定为 0
        String uid = userId == null ? "0" : String.valueOf(userId);
        // 必须用点播返回的真实播放路径签名（转码后的文件名，形如 /test/xxx-yyy.mp4）
        String uri = resolvePlayUri(fieldId);
        // 试看时长，单位秒；接口入参与腾讯云实现保持一致，使用分钟
        Long previewTime = freeExpire != null && freeExpire > 0 ? freeExpire.longValue() * 60 : null;

        // 完整视频：sstring = "URI-timestamp-rand-uid-PrivateKey"
        // 试看地址：sstring = "URI-timestamp-rand-uid-PrivateKey-previewTime"
        StringBuilder sstring = new StringBuilder()
                .append(uri).append('-')
                .append(timestamp).append('-')
                .append(rand).append('-')
                .append(uid).append('-')
                .append(playKey);
        if (previewTime != null) {
            sstring.append('-').append(previewTime);
        }

        StringBuilder signature = new StringBuilder()
                .append("auth_key=")
                .append(timestamp).append('-')
                .append(rand).append('-')
                .append(uid).append('-')
                .append(md5(sstring.toString()));
        if (previewTime != null) {
            // 试看地址末尾追加 &end=<试看时长（秒）>
            signature.append("&end=").append(previewTime);
        }
        return signature.toString();
    }

    @Override
    public String getBasePlayUrl(String fileId) {
        AssertUtils.isNotBlank(fileId, FILE_KEY_IS_NULL);
        // 未转码完成时点播拿不到播放流，这里返回 null 而不是抛异常，交由上层决定是否提示
        String playUrl;
        try {
            playUrl = resolvePlayUrl(fileId);
        } catch (CommonException e) {
            log.warn("获取媒资[{}]播放地址失败：{}", fileId, e.getMessage());
            return null;
        }
        return PlayUrlUtils.stripExpiringAuth(playUrl);
    }

    /* ==================== 媒资文件上传 ==================== */

    @Override
    public MediaUploadResult uploadFile(String filename, InputStream inputStream, long contentLength) {
        AssertUtils.isNotBlank(filename, FILE_KEY_IS_NULL);
        AssertUtils.isNotNull(inputStream);
        MediaUploadResult result = new MediaUploadResult();
        result.setFilename(filename);
        try {
            // 1.向点播申请上传地址与临时凭证（VOD V2 异步接口，此处在业务线程上同步等待）
            CreateUploadVideoResponse response = createUploadVideo(
                    filename, contentLength, properties.getVod().getWorkflowId());
            CreateUploadVideoResponseBody body = response.getBody();
            String videoId = body.getVideoId();
            result.setFileId(videoId);
            result.setRequestId(body.getRequestId());

            // 2.解析上传地址（OSS 桶、Endpoint、对象名）
            JSONObject uploadAddress = decodeBase64Json(body.getUploadAddress(), UPLOAD_ADDRESS_IS_NULL);
            String endpoint = text(uploadAddress, "Endpoint");
            String bucket = text(uploadAddress, "Bucket");
            String objectKey = text(uploadAddress, "FileName");
            AssertUtils.isNotBlank(endpoint, UPLOAD_ADDRESS_IS_NULL);
            AssertUtils.isNotBlank(bucket, UPLOAD_ADDRESS_IS_NULL);
            AssertUtils.isNotBlank(objectKey, UPLOAD_ADDRESS_IS_NULL);

            // 3.解析上传凭证（临时 AccessKey + STS Token）
            JSONObject uploadAuth = decodeBase64Json(body.getUploadAuth(), UPLOAD_AUTH_IS_NULL);
            String accessKeyId = text(uploadAuth, "AccessKeyId");
            String accessKeySecret = text(uploadAuth, "AccessKeySecret");
            String securityToken = text(uploadAuth, "SecurityToken");
            AssertUtils.isNotBlank(accessKeyId, UPLOAD_AUTH_IS_NULL);
            AssertUtils.isNotBlank(accessKeySecret, UPLOAD_AUTH_IS_NULL);

            // 4.使用临时凭证上传到点播的存储桶
            uploadObject(endpoint, bucket, objectKey, accessKeyId, accessKeySecret, securityToken,
                    inputStream, contentLength);

            // 5.回查媒资信息，补齐时长、大小、封面等元数据
            fillMediaDetail(result, videoId);
            log.info("视频文件[{}]上传成功，videoId={}", filename, videoId);
            return result;
        } catch (Exception e) {
            log.error("上传视频文件【{}】失败。", filename, e);
            throw new CommonException(MEDIA_UPLOAD_ERROR, e);
        }
    }

    /**
     * 创建上传凭证，同时确保文件名符合点播的命名要求。
     */
    private CreateUploadVideoResponse createUploadVideo(String filename, Long fileSize, String workflowId) {
        String title = safeFileName(filename);
        CreateUploadVideoRequest.Builder builder = CreateUploadVideoRequest.builder()
                .title(title)
                .fileName(title);
        if (fileSize != null && fileSize > 0) {
            builder.fileSize(fileSize);
        }
        String appId = properties.getVod().getAppId();
        if (StringUtils.isNotBlank(appId)) {
            builder.appId(appId);
        }
        if (StringUtils.isNotBlank(properties.getVod().getTemplateGroupId())) {
            builder.templateGroupId(properties.getVod().getTemplateGroupId());
        }
        if (StringUtils.isNotBlank(workflowId)) {
            builder.workflowId(workflowId);
        }
        return await(vodClient.createUploadVideo(builder.build()), "申请上传视频失败");
    }

    /**
     * 使用 VOD 返回的临时凭证，通过 OSS V2 SDK 上传文件。
     * <p>点播的存储桶仅支持 V1 签名，因此这里显式指定 {@link SignerV1}。</p>
     */
    private void uploadObject(String endpoint, String bucket, String objectKey,
                              String accessKeyId, String accessKeySecret, String securityToken,
                              InputStream inputStream, long contentLength) {
        StaticCredentialsProvider credentialsProvider =
                new StaticCredentialsProvider(accessKeyId, accessKeySecret, securityToken);
        try (OSSClient vodOssClient = OSSClient.newBuilder()
                .credentialsProvider(credentialsProvider)
                .endpoint(endpoint)
                .region(properties.getVod().getRegionId())
                .signer(new SignerV1())
                .build()) {
            PutObjectRequest.Builder requestBuilder = PutObjectRequest.newBuilder()
                    .bucket(bucket)
                    .key(objectKey)
                    .body(BinaryData.fromStream(inputStream));
            if (contentLength > 0 && contentLength <= Integer.MAX_VALUE) {
                requestBuilder.contentLength((int) contentLength);
            }
            vodOssClient.putObject(requestBuilder.build());
        } catch (Exception e) {
            throw new CommonException(MEDIA_UPLOAD_ERROR, e);
        }
    }

    /**
     * 上传完成后回查媒资信息，补齐可播放地址、封面、时长与大小。
     * <p>刚上传的媒资通常还在转码，此时播放地址为空，不影响上传结果。</p>
     */
    private void fillMediaDetail(MediaUploadResult result, String videoId) {
        try {
            List<Media> mediaList = queryMediaInfos(videoId);
            if (CollUtils.isEmpty(mediaList)) {
                return;
            }
            Media media = mediaList.get(0);
            result.setMediaUrl(media.getMediaUrl());
            result.setCoverUrl(media.getCoverUrl());
        } catch (Exception e) {
            // 媒资信息回查失败不影响上传结果，后续仍可通过 /medias 保存并回查
            log.warn("上传后回查媒资信息失败，videoId={}", videoId, e);
        }
    }

    /* ==================== 媒资删除 ==================== */

    @Override
    public void deleteFile(String fileId) {
        AssertUtils.isNotBlank(fileId, FILE_KEY_IS_NULL);
        try {
            DeleteVideoRequest request = DeleteVideoRequest.builder()
                    .videoIds(fileId)
                    .build();
            await(vodClient.deleteVideo(request), MEDIA_DELETE_ERROR);
        } catch (CommonException e) {
            throw e;
        } catch (Exception e) {
            throw new CommonException(MEDIA_DELETE_ERROR, e);
        }
    }

    @Override
    public void deleteFiles(List<String> fileIds) {
        if (CollUtils.isEmpty(fileIds)) {
            return;
        }
        List<String> ids = fileIds.stream().filter(StringUtils::isNotBlank).toList();
        if (ids.isEmpty()) {
            return;
        }
        // 点播 DeleteVideo 单次最多支持 20 个视频 ID，超出必须分批
        for (int i = 0; i < ids.size(); i += VOD_DELETE_BATCH_SIZE) {
            int end = Math.min(i + VOD_DELETE_BATCH_SIZE, ids.size());
            deleteFile(String.join(",", ids.subList(i, end)));
        }
    }

    /* ==================== 媒资信息查询 ==================== */

    @Override
    public List<Media> queryMediaInfos(String... fileIds) {
        if (fileIds == null || fileIds.length == 0) {
            return Collections.emptyList();
        }
        List<String> ids = new ArrayList<>(fileIds.length);
        for (String fileId : fileIds) {
            if (StringUtils.isNotBlank(fileId)) {
                ids.add(fileId);
            }
        }
        if (ids.isEmpty()) {
            return Collections.emptyList();
        }
        GetVideoInfosRequest request = GetVideoInfosRequest.builder()
                .videoIds(String.join(",", ids))
                .build();
        // await 已把底层异常统一包装为业务异常（含超时），此处无需再包一层
        GetVideoInfosResponse response = await(vodClient.getVideoInfos(request), MEDIA_QUERY_ERROR);
        GetVideoInfosResponseBody body = response.getBody();
        if (body == null || CollUtils.isEmpty(body.getVideoList())) {
            return Collections.emptyList();
        }
        List<Media> list = new ArrayList<>(body.getVideoList().size());
        for (GetVideoInfosResponseBody.VideoList video : body.getVideoList()) {
            Media media = new Media();
            media.setFileId(video.getVideoId());
            media.setFilename(video.getTitle());
            media.setDuration(video.getDuration());
            media.setSize(video.getSize());
            media.setStatus(toFileStatus(video.getStatus()));
            // 播放地址与封面取自播放信息接口（转码完成后才可用），不本地拼接
            GetPlayInfoResponseBody playBody = null;
            String playUrl = null;
            try {
                playBody = findPlayInfo(video.getVideoId());
                GetPlayInfoResponseBody.PlayInfo playInfo = selectPlayInfo(playBody);
                playUrl = playInfo == null ? null : playInfo.getPlayURL();
                if (playInfo != null && playInfo.getSize() != null) {
                    media.setSize(playInfo.getSize());
                }
            } catch (CommonException e) {
                // 未转码完成或无可播放流时不应中断整个列表查询
                log.warn("获取媒资[{}]播放信息失败：{}", video.getVideoId(), e.getMessage());
            }
            // 入库的地址必须剥掉会过期的 auth_key，否则等于存了一个定时炸弹
            media.setMediaUrl(PlayUrlUtils.stripExpiringAuth(playUrl));
            media.setCoverUrl(firstCoverUrl(coverUrlOf(playBody), video.getCoverURL(), video.getSnapshots()));
            if (StringUtils.isNotBlank(playUrl)) {
                // 缓存完整播放地址，供播放签名取 URI 与下发基础地址复用
                cachePlayUrl(video.getVideoId(), playUrl);
            }
            list.add(media);
        }
        return list;
    }

    /* ==================== 内部工具方法 ==================== */

    /**
     * 同步等待异步接口结果，超时后抛出业务异常。
     */
    private <T> T await(CompletableFuture<T> future, String errorMessage) {
        try {
            return future.get(VOD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CommonException(errorMessage, e);
        } catch (Exception e) {
            throw new CommonException(errorMessage, e);
        }
    }

    /**
     * 解析点播返回的 Base64 编码的 JSON 信息。
     */
    private JSONObject decodeBase64Json(String base64, String errorMessage) {
        AssertUtils.isNotBlank(base64, errorMessage);
        byte[] decoded = Base64.getDecoder().decode(base64);
        return JSON.parseObject(new String(decoded, StandardCharsets.UTF_8));
    }
    // 原实现（Jackson）：
    // private JsonNode decodeBase64Json(String base64, String errorMessage) throws Exception {
    //     AssertUtils.isNotBlank(base64, errorMessage);
    //     byte[] decoded = Base64.getDecoder().decode(base64);
    //     return objectMapper.readTree(new String(decoded, StandardCharsets.UTF_8));
    // }

    private String text(JSONObject node, String field) {
        return node == null ? null : node.getString(field);
    }
    // 原实现（Jackson）：
    // private String text(JsonNode node, String field) {
    //     JsonNode value = node.get(field);
    //     return value == null || value.isNull() ? null : value.asText();
    // }

    /**
     * 封面优先取播放信息里的封面，其次取媒资封面，最后取截图。
     */
    private String firstCoverUrl(String playCoverUrl, String coverUrl, List<String> snapshots) {
        if (StringUtils.isNotBlank(playCoverUrl)) {
            return playCoverUrl;
        }
        if (StringUtils.isNotBlank(coverUrl)) {
            return coverUrl;
        }
        return CollUtils.isEmpty(snapshots) ? null : snapshots.get(0);
    }

    /**
     * 点播媒资状态映射为本地文件状态。
     */
    private FileStatus toFileStatus(String vodStatus) {
        if (VOD_STATUS_NORMAL.equalsIgnoreCase(vodStatus)) {
            return FileStatus.PROCESSED;
        }
        if (VOD_STATUS_TRANSCODING.equalsIgnoreCase(vodStatus)) {
            return FileStatus.UPLOADED;
        }
        return FileStatus.UPLOADED;
    }

    /* ==================== 播放地址 ==================== */

    /**
     * 查询点播播放信息。
     *
     * @return 播放信息响应体；查询失败时由调用方决定是否降级
     */
    private GetPlayInfoResponseBody findPlayInfo(String videoId) {
        GetPlayInfoRequest request = GetPlayInfoRequest.builder()
                .videoId(videoId)
                .build();
        GetPlayInfoResponse response = await(vodClient.getPlayInfo(request), MEDIA_QUERY_ERROR);
        return response.getBody();
    }

    /**
     * 从播放信息响应体中挑选一条最合适的播放流。
     */
    private GetPlayInfoResponseBody.PlayInfo selectPlayInfo(GetPlayInfoResponseBody body) {
        if (body == null || body.getPlayInfoList() == null) {
            return null;
        }
        return selectPlayInfo(body.getPlayInfoList().getPlayInfo());
    }

    /**
     * 从多条播放流中挑选一条：
     * <ul>
     *     <li>优先 mp4（浏览器原生可播，兼容性最好）</li>
     *     <li>同格式下取码率最高的一条</li>
     * </ul>
     */
    private GetPlayInfoResponseBody.PlayInfo selectPlayInfo(List<GetPlayInfoResponseBody.PlayInfo> candidates) {
        if (CollUtils.isEmpty(candidates)) {
            return null;
        }
        GetPlayInfoResponseBody.PlayInfo best = null;
        for (GetPlayInfoResponseBody.PlayInfo candidate : candidates) {
            if (candidate == null || StringUtils.isBlank(candidate.getPlayURL())) {
                continue;
            }
            if (best == null || isBetterStream(candidate, best)) {
                best = candidate;
            }
        }
        return best;
    }

    /**
     * 播放信息里的封面地址。
     */
    private String coverUrlOf(GetPlayInfoResponseBody body) {
        if (body == null || body.getVideoBase() == null) {
            return null;
        }
        return body.getVideoBase().getCoverURL();
    }

    private boolean isBetterStream(GetPlayInfoResponseBody.PlayInfo candidate,
                                   GetPlayInfoResponseBody.PlayInfo current) {
        boolean candidateMp4 = isMp4(candidate);
        boolean currentMp4 = isMp4(current);
        if (candidateMp4 != currentMp4) {
            return candidateMp4;
        }
        return bitrateOf(candidate) > bitrateOf(current);
    }

    private boolean isMp4(GetPlayInfoResponseBody.PlayInfo playInfo) {
        if (StringUtils.isBlank(playInfo.getFormat())) {
            String url = playInfo.getPlayURL();
            return StringUtils.isNotBlank(url) && url.toLowerCase().contains(".mp4");
        }
        return "mp4".equalsIgnoreCase(playInfo.getFormat());
    }

    private long bitrateOf(GetPlayInfoResponseBody.PlayInfo playInfo) {
        String bitrate = playInfo.getBitrate();
        if (StringUtils.isBlank(bitrate)) {
            return 0L;
        }
        try {
            return Long.parseLong(bitrate.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /**
     * 解析出用于 URL 鉴权的请求路径（不含协议、域名、端口与查询串）。
     * <p>点播返回的播放地址形如
     * {@code http://example.aliyundoc.com/test/bee21427ca33...-19bd8528c1d5....mp4?auth_key=xxx}，
     * 鉴权时 URI 取 {@code /test/bee21427ca33...-19bd8528c1d5....mp4}。</p>
     */
    private String uriPathOf(String playUrl) {
        return PlayUrlUtils.pathOf(playUrl);
    }

    /**
     * 获取点播返回的完整播放地址（可能自带 auth_key）。
     * <p>优先取缓存；缓存未命中时回查点播并写入缓存。</p>
     */
    private String resolvePlayUrl(String videoId) {
        String cached = playUrlCache.get(videoId);
        if (StringUtils.isNotBlank(cached)) {
            return cached;
        }
        GetPlayInfoResponseBody.PlayInfo playInfo = selectPlayInfo(findPlayInfo(videoId));
        AssertUtils.isNotNull(playInfo, PLAY_URL_NOT_READY);
        AssertUtils.isNotBlank(playInfo.getPlayURL(), PLAY_URL_NOT_READY);
        cachePlayUrl(videoId, playInfo.getPlayURL());
        return playInfo.getPlayURL();
    }

    /**
     * 获取用于播放签名的真实播放路径。
     * <p>优先取 {@link #queryMediaInfos} 缓存的地址；缓存未命中时回查点播。</p>
     */
    private String resolvePlayUri(String videoId) {
        String uri = uriPathOf(resolvePlayUrl(videoId));
        AssertUtils.isNotBlank(uri, PLAY_URL_NOT_READY);
        return uri;
    }

    /**
     * 缓存播放地址；缓存只用于复用，容量触顶时整体清空重建。
     */
    private void cachePlayUrl(String videoId, String playUrl) {
        if (StringUtils.isBlank(videoId) || StringUtils.isBlank(playUrl)) {
            return;
        }
        if (playUrlCache.size() >= PLAY_URI_CACHE_MAX_SIZE && !playUrlCache.containsKey(videoId)) {
            playUrlCache.clear();
        }
        playUrlCache.put(videoId, playUrl);
    }

    /**
     * 点播对文件名有长度与字符限制，这里统一做兜底处理。
     */
    private String safeFileName(String filename) {
        String name = filename;
        if (StringUtils.isBlank(name)) {
            name = "media-" + Instant.now().toEpochMilli() + ".mp4";
        }
        for (char illegal : VOD_FILE_NAME_ILLEGAL_CHARS.toCharArray()) {
            name = name.replace(illegal, '_');
        }
        if (name.length() > VOD_FILE_NAME_MAX_LENGTH) {
            name = name.substring(0, VOD_FILE_NAME_MAX_LENGTH);
        }
        return name;
    }

    /**
     * 计算 MD5（小写十六进制）。
     */
    private String md5(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new CommonException(PLAY_SIGNATURE_ERROR, e);
        }
    }
}
