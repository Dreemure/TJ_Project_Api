package com.tjxt.tjxeam.Model.Dto;

import com.tjxt.tjcommon.Validate.Annotations.EnumValid;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;

/**
 * <p>
 * 开始练习/考试（取题）表单实体
 * </p>
 *
 * <p>契约上三个字段都是可选的（所以除了 type 的取值范围外不加校验注解），但 {@code sectionId}
 * 是定位题目的唯一入口：不传时 {@code ExamRecordServiceImpl} 会直接报 400，而不是静默返回
 * 空题目列表 —— 空列表会让「前端漏传参数」和「小节真的没配题」长得一模一样，排查成本很高。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "开始练习/考试（取题）表单实体")
public class ExamFormDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "小节id，题目通过 question_biz 关联在小节下，取题必传")
    private Long sectionId;

    @Schema(description = "类型：1练习，2考试；不传按练习处理")
    @EnumValid(enumeration = {1, 2}, message = "考试类型错误")
    private Integer type;

    @Schema(description = "课程id；不传时按小节回查所属课程，避免前端为了一个冗余字段多做一次查询")
    private Long courseId;
}
