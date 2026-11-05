package com.tjxt.payservice.Service;

import java.util.Map;

/**
 * 第三方支付与退款通知业务接口。
 * <p>IPayNotifyVerifier 负责可信性校验与解析，本接口负责金额校验、幂等、落库及消息投递。
 */
public interface INotifyService {

    /**
     * 处理微信支付成功通知。
     *
     * @param body 微信 POST 的原始请求体（XML/JSON 字符串，由渠道版本决定）
     */
    void handleWxPayNotify(String body);

    /**
     * 处理微信退款结果通知。
     *
     * @param body 微信 POST 的原始请求体
     */
    void handleWxPayRefundNotify(String body);

    /**
     * 处理支付宝异步通知。
     *
     * @param request 支付宝通知的表单参数
     */
    void handleAliPayNotify(Map<String, String> request);
}
