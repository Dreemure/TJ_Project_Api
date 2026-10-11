package com.tjxt.tjlearning.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Schema(description = "互动回答信息")
public class ReplyVO {

    @Schema(description = "id")
    private Long id;

    @Schema(description = "回答内容")
    private String content;

    @Schema(description = "是否匿名提问")
    private Boolean anonymity;

    @Schema(description = "是否隐藏")
    private Boolean hidden;

    @Schema(description = "评论数量")
    private Integer replyTimes;

    @Schema(description = "创建时间，也就是回答时间")
    private LocalDateTime createTime;


    @Schema(description = "当前回复者id")
    private Long userId;

    @Schema(description = "当前回复者昵称")
    private String userName;

    @Schema(description = "当前回复者头像")
    private String userIcon;

    @Schema(description = "当前回复者类型，2-学员，其它-老师")
    private Integer userType;


    /**
     * 当前登录用户是否点过赞。
     *
     * <p><b>数据来源</b>：tj-remark 的 gRPC {@code RemarkService.IsBizLiked}
     * （SDK 的 {@code RemarkGrpcClient#isBizLiked}，{@code bizType=QA} 的点赞记录由 remark 的
     * {@code POST /remark/v2/likes} 写入），与 {@link NoteVO#liked} 同一条通路
     * （差别只在 bizType：笔记是 NOTE、回答/评论是 QA）。
     * 客户端内部已降级：remark 不可用时返回空 Set，页面照常展示（所有 liked 都是 false）。</p>
     */
    @Schema(description = "是否点过赞")
    private Boolean liked;

    /**
     * 点赞数量。
     *
     * <p><b>数据来源（本次改造：不再是库里的异步冗余字段）</b>：
     * tj-remark 的 gRPC {@code RemarkService.GetLikedTimes}
     * （SDK 的 {@code RemarkGrpcClient#getLikedTimes}，{@code bizType = LikeBizType.QA}），
     * 读的是 remark 侧 Redis 的<b>点赞集合</b> {@code likes:set:biz:type:QA:{bizId}} 的基数
     * （{@code SCARD}）—— <b>实时值</b>，也就是"当前有多少人赞过"，
     * 与 {@link NoteVO#likedTimes} 同一条通路（差别只在 bizType：笔记是 NOTE、回答/评论是 QA）。
     * 特别地，它<b>不是</b>读 {@code likes:times:type:QA} 那个 ZSet：那是定时任务用
     * {@code ZPOPMIN} 取走即删的"待通知增量队列"，不是点赞数存储。</p>
     *
     * <p><b>★ 为什么不再用 {@code interaction_reply.liked_times}</b>：那是 remark 侧
     * {@code LikedTimesCheckJob} 把 Redis 增量经 MQ（routingKey {@code QA.times.changed}）
     * 发出来、由 {@code LikeTimesChangeListener} 异步 update 的<b>冗余字段</b>：
     * 有秒级延迟，且依赖 remark 侧定时任务被真正调度 —— 用户点完赞立刻刷新很可能还是旧数字。
     * 改成实时查询后，这个库列仍然存在（消费端没删，历史数据仍在），只是不再作为出参来源。</p>
     *
     * <p><b>兜底语义（未变）</b>：RPC 失败 / 该回答从未被赞过 / 查不到 → 0（非 null）。
     * 前端 {@code askDetails.vue} 直接 {@code {{ item.likedTimes }}} 渲染，null 会渲染成空括号，
     * 所以 {@code InteractionReplyServiceImpl} 在出参处用 {@code likedTimesOrZero} 统一兜底。</p>
     *
     * <p><b>时效性</b>：查询走的是点赞集合的 {@code SCARD}，是精确的实时值，
     * 与 remark 用 {@code ZPOPMIN} 消费同一个 ZSet 队列的定时任务互不影响 ——
     * 那个任务跑与不跑，这里查到的点赞数都一样。</p>
     */
    @Schema(description = "点赞数量（来自 remark 的 GetLikedTimes 实时查询；查不到时为 0，非 null）")
    private Integer likedTimes;

    @Schema(description = "目标用户名字")
    private String targetUserName;
}

