package com.tjxt.tjcourse.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程分类信息。
 */
@Schema(description = "课程分类信息")
@Data
public class CategoryVO {

    @Schema(description = "课程分类id")
    private Long id;

    @Schema(description = "课程分类名称")
    private String name;

    @Schema(description = "三级分类数量")
    private Integer thirdCategoryNum;

    @Schema(description = "课程数量")
    private Integer courseNum;

    @Schema(description = "状态：1：正常，2：禁用")
    private Integer status;

    @Schema(description = "状态描述")
    private String statusDesc;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;

    @Schema(description = "排序")
    private Integer index;

    @Schema(description = "父id")
    private Long parentId;

    @Schema(description = "级别")
    private Integer level;

    @Schema(description = "子分类列表")
    private List<CategoryVO> children;
}
