package com.tjxt.tjcourse.Constants;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Objects;

/**
 * 集中定义题目业务使用的常量。
 */
public class SubjectConstants {

    /**
     * 定义类型在业务中的可选值。
     */
    @AllArgsConstructor
    @Getter
    public enum Type {
        SIGNLE_CHOICE(1, "单选题"),
        MUtiple_CHOICE(2, "多选题"),
        NON_DIRECTIONAL_CHOICE(3, "不定向选择题"),
        JUDGEMENT_QUESTION(4, "判断题");
        private final Integer type;
        private final String desc;

        /**
         * 读取题目类型的展示说明。
         *
         * @param subjectType 传入的题目类型
         * @return 生成或查询得到的降序文本
         */
        public static String desc(Integer subjectType) {
            for (Type type : values()) {
                if (Objects.equals(type.type, subjectType)) {
                    return type.desc;
                }
            }
            return null;
        }

    }

    /**
     * 定义题目难度和对应的展示说明。
     */
    @AllArgsConstructor
    @Getter
    public enum Difficult {
        EASY(1, "简单"), MEDIUM(2, "中等"), DIFFICULT(3, "困难");
        private final Integer type;
        private final String desc;

        /**
         * 读取题目难度的展示说明。
         *
         * @param type 传入的类型
         * @return 生成或查询得到的降序文本
         */
        public static String desc(Integer type) {
            for (Difficult difficult : values()) {
                if (Objects.equals(difficult.getType(), type)) {
                    return difficult.desc;
                }
            }
            return null;
        }
    }
}
