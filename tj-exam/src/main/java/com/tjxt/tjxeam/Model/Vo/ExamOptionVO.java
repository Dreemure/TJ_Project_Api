package com.tjxt.tjxeam.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;

/**
 * <p>
 * 选项 VO：{@code {key: 'A', content: '选项内容'}}
 * </p>
 *
 * <p>题库里选项存的是纯字符串数组（见 question_detail.options），前端要的是带标号的
 * 结构，所以 key 由下标生成（0→A、1→B…），不落库 —— 落库就会出现「题库改了顺序、
 * 历史记录里的字母跟着错位」的问题。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "选项")
public class ExamOptionVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "选项标识，如 A/B/C/D")
    private String key;

    @Schema(description = "选项内容，可能含 HTML 片段")
    private String content;
}
