package com.tjxt.tjpromotion.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 兑换码（管理端"分页查询兑换码"）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "兑换码实体")
public class ExchangeCodeVO {

    @Schema(description = "兑换码id（= 序列号）")
    private Integer id;

    @Schema(description = "兑换码")
    private String code;
}
