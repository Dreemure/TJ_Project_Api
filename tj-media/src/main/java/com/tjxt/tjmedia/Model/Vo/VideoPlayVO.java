package com.tjxt.tjmedia.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 视频播放信息。
 */
@Data
@Schema(description = "视频播放信息")
public class VideoPlayVO {

    @Schema(description = "视频唯一标示", example = "12412534535143242")
    private String fileId;

    @Schema(description = "播放鉴权串，形如 auth_key=xxx（前端自行拼接时使用）",
            example = "auth_key=1730000000-123456-0-0e9048c8c7de46b6015618f42de7f1a2")
    private String signature;

    @Schema(description = "可直接播放的完整地址（已带鉴权参数，前端直接用即可）",
            example = "http://example.aliyundoc.com/test/xxx-yyy.mp4?auth_key=1730000000-123456-0-0e9048c8c7de46b6015618f42de7f1a2")
    private String mediaUrl;
}

