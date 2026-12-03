package com.tjxt.tjcommon.Enums;

/**
 * 定义基础枚举在业务中的可选值。
 */
public interface BaseEnum {
    /**
     * 读取值。
     *
     * @return 该计算或查询得到的数值
     */
    int getValue();
    /**
     * 读取降序。
     *
     * @return 生成或查询得到的降序文本
     */
    String getDesc();

    /**
     * 判断传入值是否等于当前枚举的业务编码。
     *
     * @param value 传入的值
     * @return 本次条件判断的结果
     */
    default boolean equalsValue(Integer value){
        if (value == null) {
            return false;
        }
        return getValue() == value;
    }
}
