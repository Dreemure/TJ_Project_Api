package com.tjxt.tjsearch.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 感兴趣的分类 VO。
 *
 * <p>与 SDK 的 {@code CategoryBasicDTO} 字段有重叠，但这里是"对外输出模型"，
 * 与"服务间传输模型"职责不同，故按老项目保留独立类（老项目也是两个类并存）。</p>
 */
@Data
@Schema(description = "感兴趣的分类")
public class InterestCategoryVO {
    @Schema(description = "分类id", example = "1")
    private Long id;
    @Schema(description = "分类名称", example = "Java")
    private String name;
}
