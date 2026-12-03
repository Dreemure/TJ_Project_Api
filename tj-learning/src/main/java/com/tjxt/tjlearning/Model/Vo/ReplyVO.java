package com.tjxt.tjlearning.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 互动回答信息。
 */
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
     * 实时点赞总数，读取 QA 点赞集合的 SCARD，缺失或降级时为 0。
     * <p>不使用异步回写的冗余字段，避免展示延迟。
     */
    @Schema(description = "点赞数量（来自 remark 的 GetLikedTimes 实时查询；查不到时为 0，非 null）")
    private Integer likedTimes;

    @Schema(description = "目标用户名字")
    private String targetUserName;
}

