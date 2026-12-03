package com.tjxt.tjlearning.Enums;

import com.alibaba.fastjson2.annotation.JSONCreator;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 定义积分记录类型在业务中的可选值。
 */
@Getter
public enum PointsRecordType implements BaseEnum {

    LEARNING(1, "课程学习", 50),
    SIGN(2, "每日签到", 0),
    QA(3, "课程问答", 20),
    NOTE(4, "课程笔记", 20),
    COMMENT(5, "课程评价", 0),
    ;

    @EnumValue
    @JSONField
    final int value;
    final String desc;
    final int maxPoints;

    PointsRecordType(int value, String desc, int maxPoints) {
        this.value = value;
        this.desc = desc;
        this.maxPoints = maxPoints;
    }

    /**
     * 解析积分记录类型。
     *
     * @param value 传入的值
     * @return 积分记录类型
     */
    @JSONCreator
    public static PointsRecordType of(Integer value){
        if (value == null) {
            return null;
        }
        for (PointsRecordType status : values()) {
            if (status.equalsValue(value)) {
                return status;
            }
        }
        return null;
    }
}
