package com.tjxt.paydomain.Constants;

/**
 * 支付模块公共常量。
 *
 * <p>声明成 interface 而不是 class：老项目就是接口常量（隐式 {@code public static final}），
 * 调用方直接 {@code PayConstants.ALI_CHANNEL_CODE} 引用，保持 1:1 迁移可避免大面积改引用。</p>
 *
 * <p>为什么把渠道码常量放在这里而不是从 {@link PayChannel} 枚举名取：
 * 这两个字符串会被写进请求参数、Redis key、对账日志，历史上就是硬编码字面量，
 * 属于对外协议的一部分，改动的风险远大于收益，因此原样保留。</p>
 */
public interface PayConstants {

    /**
     * 支付宝渠道码，与 {@link PayChannel#aliPay} 的枚举名一致。
     */
    String ALI_CHANNEL_CODE = "aliPay";
    /**
     * 微信渠道码，与 {@link PayChannel#wxPay} 的枚举名一致。
     */
    String WX_CHANNEL_CODE = "wxPay";

    /**
     * redis key 前缀模板。
     *
     * <p>这些 key 用 {@code #{...}} 占位（Spring SpEL 风格），由 pay-service 侧统一做
     * 表达式求值，因此**格式不能改**：改一个字就等于换了 key，历史数据、分布式锁、
     * 幂等标记会全部失效。这里只做常量搬运。</p>
     */
    interface RedisKeyFormatter {
        String PAY_APPLY = "pay:apply:bizOrderNo:#{payApplyDTO.bizOrderNo}";
        String PAY_NOTIFY = "pay:notify:payOrderNo:#{tradingOrderNo}";
        String PAY_ORDER_CHECK_TASK = "pay:notify:payOrderNo:#{payOrder.payOrderNo}";

        String REFUND_APPLY = "pay:refund:bizOrderNo:#{refundApplyDTO.bizOrderNo}";

        String PAY_GET_NOTIFY_LOCK = "PAY:GET_NOTIFY_ORDERS";
        String REFUND_NOTIFY = "REFUND:NOTIFY_#{refundOrder.id}";
        String REFUND_GET_NOFIGY_LOCK = "REFUND:GET_NOTIFY_ORDERS";
        String REFUND_QUERY_TASK = "PAY:QUERY_#{refundOrderId}";
    }
}
