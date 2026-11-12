package com.tjxt.tjremark.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 点赞记录表单实体（前端"点赞 / 取消点赞"请求体）。
 *
 * <p>字段与老项目 {@code com.tianji.remark.domain.dto.LikeRecordFormDTO} 完全一致：
 * 老项目用 springfox 的 {@code @ApiModel/@ApiModelProperty}，新项目统一换成 springdoc 的
 * {@code @Schema}；老项目的 {@code javax.validation} 换成 {@code jakarta.validation}。</p>
 *
 * <p>三个字段都标了 {@code @NotNull}：{@code liked} 尤其重要 —— 它是 {@code Boolean} 包装类型，
 * 若前端不传而代码直接取值参与三元表达式，会拆箱 NPE；在入口处拦住它，
 * 比在业务分支里到处判空更省事。</p>
 *
 */
@Data
@Schema(description = "点赞记录表单实体")
public class LikeRecordFormDTO {

    @Schema(description = "点赞业务id")
    @NotNull(message = "业务id不能为空")
    private Long bizId;

    @Schema(description = "点赞业务类型")
    @NotBlank(message = "业务类型不能为空")
    private String bizType;

    @Schema(description = "是否点赞，true：点赞；false：取消点赞")
    @NotNull(message = "是否点赞不能为空")
    private Boolean liked;
}
