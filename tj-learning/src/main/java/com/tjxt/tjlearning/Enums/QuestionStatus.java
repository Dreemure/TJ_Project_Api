package com.tjxt.tjlearning.Enums;

import akka.stream.impl.FanIn;
import com.alibaba.fastjson2.annotation.JSONCreator;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.EnumValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 定义问题状态在业务中的可选值。
 */
@Getter
public enum QuestionStatus implements BaseEnum {

    UN_CHECK(0, "未查看"),
    CHECKED(1, "已查看"),
    ;

    @JSONField
    @EnumValue
    final int value;
    final String desc;

    QuestionStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 解析问题状态。
     *
     * @param value 传入的值
     * @return 问题状态
     */
    @JSONCreator
    public static QuestionStatus of(Integer value){
        if (value == null) {
            return null;
        }
        for (QuestionStatus status : values()) {
            if (status.equalsValue(value)) {
                return status;
            }
        }
        return null;
    }
}
