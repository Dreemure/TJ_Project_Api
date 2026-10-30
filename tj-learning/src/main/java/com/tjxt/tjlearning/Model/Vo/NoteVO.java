package com.tjxt.tjlearning.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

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
     * 点赞数量。
     *
     * <p><b>数据来源</b>：tj-remark 的 gRPC 接口 {@code RemarkService.GetLikedTimes}
     * （SDK 里的 {@code RemarkGrpcClient#getLikedTimes}，{@code bizType = LikeBizType.NOTE}），
     * 它读的是 remark 侧 Redis 的<b>点赞集合</b>
     * {@code likes:set:biz:type:NOTE:{bizId}} 的基数（{@code SCARD}），
     * 也就是<b>当前点赞总数</b>（与 {@link #liked} 不同：那个是"当前登录用户点没点过"）。
     * 特别地，它<b>不是</b>读 {@code likes:times:type:NOTE} 那个 ZSet ——
     * 那是定时任务 {@code LikedTimesCheckJob} 用 {@code ZPOPMIN} 取走即删的"待通知增量队列"，
     * 不是点赞数存储，拿它查询会在定时任务跑起来后把数字变成 0。</p>
     *
     * <p><b>★ 为什么不落库</b>：{@code note} 表<b>没有</b> {@code liked_times} 列
     * （{@code Note} 实体也就没有该字段），这个值每次分页查询时现取现填，
     * 因此也不需要给 note 加列、不需要 NOTE 的 MQ 消费端去回写 ——
     * 以前"恒为 null"的根因（没有查询通路）已经由 {@code GetLikedTimes} RPC 解决。</p>
     *
     * <p><b>兜底语义</b>：查不到（该笔记从未被赞过，或 RPC 降级）时填 <b>0</b>，
     * 不让前端拿到 null。注意 0 与"未知"在 UI 上无法区分，这是有意的取舍
     * （与 {@link ReplyVO#likedTimes} 保持同一口径）。</p>
     *
     * <p><b>时效性</b>：上面这条查询路径给的是精确的实时值，与 remark 的定时通知链路
     * （{@code LikedTimesCheckJob} 用 {@code ZPOPMIN} 消费增量队列、再经 MQ 回写业务库）
     * 互不影响 —— 那个任务跑与不跑，这里查到的点赞数都一样。</p>
     */
    @Schema(description = "点赞数量（来自 remark 的 GetLikedTimes 实时查询；查不到时为 0，非 null）")
    private Integer likedTimes;
}
