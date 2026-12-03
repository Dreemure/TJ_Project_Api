package com.tjxt.tjlearning.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 笔记信息。
 */
@Data
@Schema(description = "笔记信息")
public class NoteVO {

    @Schema(description = "主键id")
    private Long id;

    @Schema(description = "笔记内容")
    private String content;

    @Schema(description = "记录笔记时的视频播放时间，单位秒")
    private Integer noteMoment;

    @Schema(description = "是否是隐私笔记，默认false")
    private Boolean isPrivate;

    @Schema(description = "是否是采集的笔记")
    private Boolean isGathered;

    @Schema(description = "作者id")
    private Long authorId;

    @Schema(description = "作者名字")
    private String authorName;

    @Schema(description = "作者头像")
    private String authorIcon;

    @Schema(description = "笔记发布时间", example = "2022-7-18 19:52:36")
    private LocalDateTime createTime;

    /**
     * 当前登录用户是否点过赞。
     *
     * <p><b>数据来源</b>：tj-remark 的 gRPC 接口 {@code RemarkService.IsBizLiked}
     * （SDK 里的 {@code RemarkGrpcClient#isBizLiked}，{@code bizType=NOTE} 的点赞记录
     * 由 remark 的 {@code POST /remark/v2/likes} 写入）。**没有**在 tj-learning 里另写点赞接口：
     * 点赞是 remark 的通用能力（QA/NOTE 共用一套记录），重复实现只会跑出两套口径。</p>
     *
     * <p>与 {@code ReplyVO} 的同名字段保持一致（前端两个页面的渲染逻辑可以共用）。</p>
     */
    @Schema(description = "当前登录用户是否点过赞")
    private Boolean liked;

    /**
     * 实时点赞总数，读取 NOTE 点赞集合的 SCARD，缺失或降级时为 0。
     * <p>不是待通知 ZSet 的值，也不依赖定时任务落库。
     */
    @Schema(description = "点赞数量（来自 remark 的 GetLikedTimes 实时查询；查不到时为 0，非 null）")
    private Integer likedTimes;
}
