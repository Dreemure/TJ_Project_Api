package com.tjxt.tjlearning.Model.Vo;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 学习计划分页统计结果。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "学习计划分页统计结果")
public class LearningPlanPageVO extends PageDTO<LearningPlanVO> {

    @Schema(description = "本周积分值")
    private Integer weekPoints;
    @Schema(description = "本周完成的计划数量")
    private Integer weekFinished;
    @Schema(description = "总的计划学习数量")
    private Integer weekTotalPlan;

    /**
     * 用调用方提供的数据创建学习计划分页。
     */
    public LearningPlanPageVO() {
    }

    /**
     * 分页处理学习计划分页信息。
     *
     * @param total 传入的总量
     * @param pages 数据库分页对象，提供记录及总条数
     * @param list 待转换的记录列表
     * @return 学习计划分页
     */
    public LearningPlanPageVO pageInfo(Long total, Long pages, List<LearningPlanVO> list) {
        this.total = total;
        this.pages = pages;
        this.list = list;
        return this;
    }

    /**
     * 分页处理空。
     *
     * @param page 分页参数或已查出的分页对象
     * @return 学习计划分页
     */
    public LearningPlanPageVO emptyPage(Page<?> page) {
        this.total = page.getTotal();
        this.pages = page.getPages();
        return this;
    }

}
