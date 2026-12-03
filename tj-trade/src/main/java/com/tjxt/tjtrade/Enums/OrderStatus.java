package com.tjxt.tjtrade.Enums;

import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 订单状态。
 * <p>移植自老项目 {@code com.tianji.trade.constants.OrderStatus}，语义完全一致：
 * value 对应 {@code tj_trade.order.status} 与 {@code order_detail.status} 的列值。</p>
 */
@AllArgsConstructor
@Getter
public enum OrderStatus implements BaseEnum {

    NO_PAY(1, "待支付", "下单"),
    PAYED(2, "已支付", "付款"),
    CLOSED(3, "已关闭", "交易关闭"),
    FINISHED(4, "已完成", "交易完成"),
    ENROLLED(5, "已报名", "免费报名"),
    REFUNDED(6, "申请退款", "申请退款");

    private final int value;
    private final String desc;
    /** 订单进度节点名称（管理端订单进度条用） */
    private final String progressName;

    /**
     * 按值取枚举。
     *
     * @param value 状态值
     * @return 枚举；无匹配或 null 时返回 null
     */
    public static OrderStatus of(Integer value) {
        if (value == null) {
            return null;
        }
        for (OrderStatus status : values()) {
            if (status.equalsValue(value)) {
                return status;
            }
        }
        return null;
    }

    /**
     * 按值取描述；无匹配返回 null（与老项目一致）
     *
     * @param value 传入的值
     * @return 生成或查询得到的降序文本
     */
    public static String desc(Integer value) {
        OrderStatus status = of(value);
        if (status == null) {
            return null;
        }
        return status.getDesc();
    }

    /**
     * 按值取进度节点名；无匹配返回 null
     *
     * @param value 传入的值
     * @return 生成或查询得到的进度文本
     */
    public static String progress(Integer value) {
        OrderStatus status = of(value);
        if (status == null) {
            return null;
        }
        return status.getProgressName();
    }

    /**
     * 只有"已支付"的订单允许申请退款
     *
     * @param value 传入的值
     * @return 本次条件判断的结果
     */
    public static boolean canRefund(Integer value) {
        return PAYED.equalsValue(value);
    }
}
