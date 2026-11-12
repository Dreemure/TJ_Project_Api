package com.tjxt.tjtrade.Model.Dto;

import com.tjxt.tjcommon.Validate.Annotations.EnumValid;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 退款审批模型。
 * <p>移植自老项目 {@code com.tianji.trade.domain.dto.ApproveFormDTO}；
 * 校验注解由 {@code javax.validation} 换成 {@code jakarta.validation}（Spring Boot 3+）。</p>
 */
@Data
@Schema(description = "退款审批模型")
public class ApproveFormDTO {

    @Schema(description = "退款id")
    @NotNull(message = "退款id不能为空")
    private Long id;

    @Schema(description = "审批类型，1：同意，2：拒绝")
    @NotNull(message = "审批类型不能为空")
    @EnumValid(enumeration = {1, 2}, message = "审批只有同意和拒绝两种操作")
    private Integer approveType;

    @Schema(description = "审批意见")
    private String approveOpinion;

    @Schema(description = "备注")
    private String remark;
}
