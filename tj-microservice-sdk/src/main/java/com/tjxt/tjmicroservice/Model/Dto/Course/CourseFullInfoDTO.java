package com.tjxt.tjmicroservice.Model.Dto.Course;

import com.alibaba.fastjson2.annotation.JSONField;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程详细信息 DTO。
 * 职责：承载课程的完整信息，包含课程基本信息、目录结构与教师列表，用于课程详情页展示。
 */
@Data
@Schema(description = "课程详细信息，包含课程、目录、教师")
public class CourseFullInfoDTO {

    @Schema(description = "课程id")
    private Long id;

    @Schema(description = "课程名称")
    private String name;

    @Schema(description = "封面链接")
    private String coverUrl;

    @Schema(description = "价格")
    private Integer price;

    @Schema(description = "一级课程分类id")
    private Long firstCateId;

    @Schema(description = "二级课程分类id")
    private Long secondCateId;

    @Schema(description = "三级课程分类id")
    private Long thirdCateId;

    @Schema(description = "课程总节数")
    private Integer sectionNum;

    @Schema(description = "课程购买有效期结束时间")
    private LocalDateTime purchaseEndTime;

    @Schema(description = "课程学习有效期")
    private Integer validDuration;

    @Schema(description = "课程章信息")
    private List<CatalogueDTO> chapters;

    @Schema(description = "老师列表")
    private List<Long> teacherIds;

    /**
     * 获取课程的三级分类id列表（不参与 JSON 序列化）。
     * @return 分类的 ID 集合
     */
    @JSONField(serialize = false, deserialize = false)
    public List<Long> getCategoryIds() {
        return List.of(firstCateId, secondCateId, thirdCateId);
    }
}
