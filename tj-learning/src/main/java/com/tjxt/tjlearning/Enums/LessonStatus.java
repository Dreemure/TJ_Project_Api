package com.tjxt.tjlearning.Enums;

import com.alibaba.fastjson2.annotation.JSONCreator;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 定义课表状态在业务中的可选值。
 */
@Getter
public enum LessonStatus implements BaseEnum {

    NOT_BEGIN(0, "未学习"),
    LEARNING(1, "学习中"),
    FINISHED(2, "已学完"),
    EXPIRED(3, "已过期"),
    ;

    @JSONField(value = true)
    @EnumValue
    final int value;
    final String desc;

    LessonStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 解析课表状态。
     *
     * @param value 传入的值
     * @return 课表状态
     */
    @JSONCreator
    public static LessonStatus of(Integer value){
        if (value == null) {
            return null;
        }
        for (LessonStatus status : values()) {
            if (status.equalsValue(value)) {
                return status;
            }
        }
        return null;
    }
}

