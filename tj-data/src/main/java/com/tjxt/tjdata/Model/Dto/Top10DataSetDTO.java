package com.tjxt.tjdata.Model.Dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * 承载实时前十排行使用的数据集。
 */
@Data
@Validated
public class Top10DataSetDTO {

    private Integer version = 0;
    @Size(min = 10, message = "数据最少设置10个")
    private List<Top10DataSetUnitDTO> data;

    /**
     * 承载实时排行某一指标的数据及展示单位。
     */
    @Data
    @Validated
    public static class Top10DataSetUnitDTO {
        @NotNull(message = "分类名称不能为空")
        private String category;
        @NotNull(message = "课程名称不能为空")
        private String name;
        @NotNull(message = "新增学员人数不能为空")
        private Integer newStuNum;
        @NotNull(message = "订单金额不能为空")
        private Double orderAmount;
    }

}
