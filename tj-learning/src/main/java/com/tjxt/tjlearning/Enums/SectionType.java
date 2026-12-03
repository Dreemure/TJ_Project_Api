package com.tjxt.tjlearning.Enums;

import com.alibaba.fastjson2.annotation.JSONCreator;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 定义小节类型在业务中的可选值。
 */
@Getter
public enum SectionType implements BaseEnum {

    VIDEO(1, "视频"),
    EXAM(2, "考试"),
    ;

    @JSONField
    @EnumValue
    final int value;
    final String desc;

    SectionType(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }


    /**
     * 解析小节类型。
     *
     * @param value 传入的值
     * @return 小节类型
     */
    @JSONCreator
    public static SectionType of(Integer value){
        if (value == null) {
            return null;
        }
        for (SectionType status : values()) {
            if (status.equalsValue(value)) {
                return status;
            }
        }
        return null;
    }
}

