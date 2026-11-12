package com.tjxt.tjpromotion.Model.Dto;

import com.tjxt.tjcommon.Validate.Annotations.EnumValid;
import com.tjxt.tjpromotion.Enums.DiscountType;
import com.tjxt.tjpromotion.Enums.ObtainType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.hibernate.validator.constraints.Range;

import java.util.List;

/**
 * 优惠券表单（新增/更新优惠券配置）。
 * <p>老项目用 springfox 的 {@code @ApiModel/@ApiModelProperty}，这里换成 springdoc 的 {@code @Schema}；
 * 校验注解从 {@code javax.validation} 换成 {@code jakarta.validation}，
 * {@code @EnumValid} 用 tj-common 的实现（它同时支持按枚举值与按枚举名校验）。</p>
 */
@Data
@Schema(description = "优惠券表单数据")
public class CouponFormDTO {

    @Schema(description = "优惠券id，新增不需要添加，更新必填")
    private Long id;

    @Schema(description = "优惠券名称")
    @NotNull(message = "优惠券名称不能为空")
    @Size(max = 20, min = 4, message = "优惠券名称长度错误")
    private String name;

    @Schema(description = "是否添限定使用范围，true：限定了，false：没限定")
    private Boolean specific;

    @Schema(description = "优惠券使用范围（三级分类id集合）")
    private List<Long> scopes;

    @Schema(description = "优惠券类型，1：每满减，2：折扣，3：无门槛，4：普通满减")
    @NotNull(message = "优惠券折扣类型不能为空")
    @EnumValid(enumeration = {1, 2, 3, 4})
    private DiscountType discountType;

    @Schema(description = "折扣门槛（分），0代表无门槛")
    private Integer thresholdAmount;

    @Schema(description = "折扣值，满减填抵扣金额（分）；打折填折扣值：80 标示打8折")
    private Integer discountValue;

    @Schema(description = "最大优惠金额（分）")
    private Integer maxDiscountAmount;

    @Schema(description = "优惠券总量")
    @Range(max = 5000, min = 1, message = "优惠券总量必须在1~5000")
    private Integer totalNum;

    @Schema(description = "每人领取的上限")
    @Range(max = 10, min = 1, message = "每人限领数量必须在1~10")
    private Integer userLimit;

    @Schema(description = "获取方式1：手动领取，2：指定发放（通过兑换码兑换）")
    @NotNull(message = "领取方式不能为空")
    @EnumValid(enumeration = {1, 2}, message = "领取方式不正确")
    private ObtainType obtainWay;
}
