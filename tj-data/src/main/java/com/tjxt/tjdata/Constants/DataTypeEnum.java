package com.tjxt.tjdata.Constants;

import lombok.AllArgsConstructor;
import lombok.Getter;
import java.util.Objects;

/**
 * 定义经营统计指标的类型与展示信息。
 */
@Getter
@AllArgsConstructor
public enum DataTypeEnum {

    VISITS(1, "访问量", "次","bar"),
    ORDER_AMOUNT(2, "订单金额", "元","bar"),
    ORDER_NUM(3, "订单笔数", "笔","line"),
    STU_NEW_NUM(4, "新增学员", "人","line"),
    CUSTOMER_UNIT_PRICE(5, "客单价", "元","bar"),
    STU_TOTAL_NUM(6, "学员总数", "人", "bar"),
    DAILY_LIVING_NUM(7, "登录学员数", "人", "bar"),
    VISITOR_NUM(8, "课程访客数", "人", "bar"),
    PURCHASE_NUM(9, "购买量", "笔", "line"),
    NULL(null, null, null,null);

    private Integer type;
    private String name;
    private String unit;
    private String axisType;

    /**
     * 按标识查找数据指标类型。
     *
     * @param type 传入的类型
     * @return 数据类型枚举
     */
    public static DataTypeEnum get(Integer type){
        for (DataTypeEnum dataTypeEnum : values()){
            if (Objects.equals(dataTypeEnum.getType(), type)) {
                return dataTypeEnum;
            }
        }
        return NULL;
    }

    /**
     * 返回指标名称与展示单位。
     *
     * @return 生成或查询得到的名称with单位文本
     */
    public String nameWithUnit(){
        return String.format("%s (%s)", name, unit);
    }

    /**
     * 输出数据指标枚举的展示信息。
     *
     * @param args 传给应用的命令行参数
     */
    public static void main(String[] args) {
        System.out.println(DataTypeEnum.ORDER_AMOUNT.nameWithUnit());
    }

}
