package com.tjxt.tjcommon.Enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 定义通用状态在业务中的可选值。
 */
@Getter
@AllArgsConstructor
public enum CommonStatus implements BaseEnum{
    DISABLE(0, "禁用"),
    ENABLE(1, "启用"),
    ;
    private final int value;
    private final String desc;

    /**
     * 解析通用状态。
     *
     * @param value 传入的值
     * @return 通用状态
     */
    public static CommonStatus of(Integer value) {
        if (value == null) {
            return null;
        }
        for (CommonStatus commonStatus : values()) {
            if (commonStatus.getValue() == value) {
                return commonStatus;
            }
        }
        return null;
    }

    /**
     * 处理降序。
     *
     * @param value 传入的值
     * @return 生成或查询得到的降序文本
     */
    public static String desc(Integer value) {
        CommonStatus status = of(value);
        return status.getDesc();
    }
}
