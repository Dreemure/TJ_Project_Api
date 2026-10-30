package com.tjxt.tjcourse.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程评价（出参）。
 *
 * <p><b>★ 匿名评价不会带昵称与头像</b>：{@code anonymous=true} 时
 * {@code userName} / {@code userIcon} 都是 null，由 Service 的出参层统一处理
 * （见 {@code CourseEvaluationServiceImpl#toVoList}）—— 不是靠前端"看到匿名标志就别显示"，
 * 那样数据已经泄露到浏览器了。</p>
 *
 * <p>注意 {@code userId} <b>也不返回</b>：匿名评价连"是谁"都不该给前端，
 * 否则前端能拿 id 反查用户，匿名就形同虚设。</p>
 *
 * @author 虎哥
 */
@Data
@Schema(description = "课程评价")
public class CourseEvaluationVO {

    @Schema(description = "评价id")
    private Long id;

    @Schema(description = "课程id")
    private Long courseId;

    @Schema(description = "评分：1-5 星")
    private Integer score;

    @Schema(description = "评价内容")
    private String content;

    @Schema(description = "是否匿名")
    private Boolean anonymous;

    @Schema(description = "评价人昵称；匿名评价为 null")
    private String userName;

    @Schema(description = "评价人头像；匿名评价为 null")
    private String userIcon;

    @Schema(description = "评价时间")
    private LocalDateTime createTime;
}
