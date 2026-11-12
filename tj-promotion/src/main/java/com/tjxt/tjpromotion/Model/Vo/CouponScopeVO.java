package com.tjxt.tjpromotion.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 优惠券使用范围（三级分类）。
 * <p>老项目里这个 VO 的 {@code id}/{@code name} 由"三级分类id + 分类全名"组成，
 * 分类名通过 SDK 的 {@code CategoryCache}（gRPC 调课程服务 + Caffeine 缓存）拿到。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "优惠券使用范围")
public class CouponScopeVO {

    @Schema(description = "范围id（三级分类id）")
    private Long id;

    @Schema(description = "范围名称（一级/二级/三级）")
    private String name;
}
