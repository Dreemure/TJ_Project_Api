package com.tjxt.tjxeam.Constats;

import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 定义问题类型在业务中的可选值。
 */
@Getter
public enum QuestionType implements BaseEnum {

    // 1：单选题，2：多选题，3：不定向选择题，4：判断题，5：主观题
    RADIO(1, "单选题"),
    MULTI(2, "多选题"),
    UNCERTAINTY(3, "不定向选择题"),
    JUDGE(4, "判断题"),
    SUBJECTIVE(5, "主观题"),
    ;
    final int value;
    final String desc;

    QuestionType(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }


    /**
     * 解析问题类型。
     *
     * @param value 传入的值
     * @return 问题类型
     */
    public static QuestionType of(Integer value){
        if (value == null) {
            return null;
        }
        for (QuestionType status : values()) {
            if (status.equalsValue(value)) {
                return status;
            }
        }
        return null;
    }

}

