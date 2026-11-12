package com.tjxt.tjpromotion.Model.Dto;

import com.tjxt.tjcommon.Utils.DateUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

/**
 * 优惠券发放表单。
 * <p>发放开始时间可空（空 = 立刻发放），发放结束时间必填；有效期既支持"发放后 N 天"（termDays），
 * 也支持指定起止时间（termBeginTime/termEndTime），两者在 {@code CouponServiceImpl.beginIssue} 里分流。</p>
 */
@Data
@Schema(description = "优惠券发放的表单实体")
public class CouponIssueFormDTO {

    @Schema(description = "优惠券id")
    private Long id;

    @Schema(description = "发放开始时间")
    @DateTimeFormat(pattern = DateUtils.DEFAULT_DATE_TIME_FORMAT)
    @Future(message = "发放开始时间必须晚于当前时间")
    private LocalDateTime issueBeginTime;

    @Schema(description = "发放结束时间")
    @Future(message = "发放结束时间必须晚于当前时间")
    @NotNull(message = "发放结束时间不能为空")
    @DateTimeFormat(pattern = DateUtils.DEFAULT_DATE_TIME_FORMAT)
    private LocalDateTime issueEndTime;

    @Schema(description = "有效天数")
    private Integer termDays;

    @Schema(description = "使用有效期开始时间")
    @DateTimeFormat(pattern = DateUtils.DEFAULT_DATE_TIME_FORMAT)
    private LocalDateTime termBeginTime;

    @Schema(description = "使用有效期结束时间")
    @DateTimeFormat(pattern = DateUtils.DEFAULT_DATE_TIME_FORMAT)
    private LocalDateTime termEndTime;
}
