package com.tjxt.paydomain.Constants;

/**
 * 支付模块错误提示信息。
 *
 * <p>为什么是 interface 常量而不是枚举/异常类：老项目这些文案被 pay-service 直接塞进
 * {@code CommonException} 的 message 返回给前端（或写进支付流水备注），文案本身参与
 * 用户可见的输出与历史数据，属于契约的一部分，1:1 平移最安全。</p>
 *
 * <p>{@link #PAY_ORDER_ALREADY_PAY_CODE}、{@link #PAY_ORDER_ALREADY_CLOSE_CODE} 是
 * 两个业务错误码（不是 HTTP 状态码），第三方回调重试逻辑靠它们区分"订单已支付/已关闭"
 * 这类无需重试的终态，因此数值也不能动。</p>
 */
public interface PayErrorInfo {
    String PAY_ORDER_ALREADY_PAY = "支付单已经支付";
    String PAY_ORDER_ALREADY_CLOSE = "支付单已经关闭";
    String PAY_ORDER_NOT_FOUND = "支付单不存在";

    String PAY_ORDER_NOT_SUCCESS = "未支付订单无法退款";

    String INVALID_PAY_CHANNEL = "支付渠道码无效";
    String INVALID_PAY_TYPE = "不支持的支付类型";

    String CREATE_PAY_ORDER_FAILED = "创建支付单失败";

    String INVALID_NOTIFY_PARAM = "无效的通知参数";

    String REPEAT_REFUND_ORDER = "不能重复退款";
    String REFUND_FAILED = "退款已经失败";

    String REFUND_ORDER_NOT_FOUND = "退款单不存在";


    int PAY_ORDER_ALREADY_PAY_CODE = 1000;
    int PAY_ORDER_ALREADY_CLOSE_CODE = 2000;
}
