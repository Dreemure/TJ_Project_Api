package com.tjxt.tjtrade.Enums;

import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 退款申请状态。
 * <p>移植自老项目 {@code com.tianji.trade.constants.RefundStatus}；
 * value 对应 {@code tj_trade.refund_apply.status} 与 {@code order_detail.refund_status} 的列值。</p>
 */
@AllArgsConstructor
@Getter
public enum RefundStatus implements BaseEnum {

    UN_APPROVE(1, "待审批", "提交退款申请"),
    CANCEL(2, "学员取消退款", "学员取消退款"),
    AGREE(3, "同意退款", "退款审批"),
    REJECT(4, "拒绝退款", "退款审批"),
    SUCCESS(5, "退款成功", "退款成功"),
    FAILED(6, "退款失败", "退款失败");

    private final int value;
    private final String desc;
    /** 订单进度节点名称 */
    private final String progressName;

    /**
     * 按值取枚举；无匹配返回 null
     *
     * @param value 传入的值
     * @return 退款状态
     */
    public static RefundStatus of(Integer value) {
        if (value == null) {
            return null;
        }
        for (RefundStatus status : values()) {
            if (status.equalsValue(value)) {
                return status;
            }
        }
        return null;
    }

    /**
     * 按值取描述；无匹配返回 null
     *
     * @param value 传入的值
     * @return 生成或查询得到的降序文本
     */
    public static String desc(Integer value) {
        RefundStatus status = of(value);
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
        RefundStatus status = of(value);
        if (status == null) {
            return null;
        }
        return status.getProgressName();
    }

    /**
     * 退款是否还在进行中（待审批 or 已同意但未出结果）。
     * <p>"进行中"期间不允许重复发起退款。</p>
     * @param value 传入的值
     * @return 本次条件判断的结果
     */
    public static boolean inProgress(Integer value) {
        if (value == null) {
            return false;
        }
        return UN_APPROVE.getValue() == value || AGREE.getValue() == value;
    }
}
