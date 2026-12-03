package com.tjxt.tjcourse.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 封装接口返回的目录简要题目数据。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CataSimpleSubjectVO {
    @Schema(description = "小节或练习id")
    private Long cataId;

    @Schema(description = "题目id")
    private List<SubjectInfo> subjects;

    /**
     * 保存题目信息及其业务标识。
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class SubjectInfo{
        private Long id;
        private String name;
    }
}
