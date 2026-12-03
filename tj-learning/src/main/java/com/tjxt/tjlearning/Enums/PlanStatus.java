package com.tjxt.tjlearning.Enums;

import com.alibaba.fastjson2.annotation.JSONCreator;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 定义计划状态在业务中的可选值。
 */
@Getter
public enum PlanStatus implements BaseEnum {

    NO_PLAN(0, "没有计划"),
    PLAN_RUNNING(1, "计划进行中"),
    ;

    @JSONField
    @EnumValue
    final int value;
    final String desc;

    PlanStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }


    /**
     * 解析计划状态。
     *
     * @param value 传入的值
     * @return 计划状态
     */
    @JSONCreator
    public static PlanStatus of(Integer value){
        if (value == null) {
            return null;
        }
        for (PlanStatus status : values()) {
            if (status.equalsValue(value)) {
                return status;
            }
        }
        return null;
    }
}

