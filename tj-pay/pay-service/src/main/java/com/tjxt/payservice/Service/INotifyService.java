package com.tjxt.payservice.Service;

import java.util.Map;

/**
 * 第三方支付/退款回调的处理服务（业务层）。
 *
 * <p><b>与老项目的签名差异（有意为之）</b>：老项目 {@code INotifyService} 直接接收
 * 微信 SDK 的 {@code NotificationRequest}，把第三方 SDK 类型与 HTTP 请求头耦合进了
 * Service 层。本次改为接收"纯字符串 / Map"：
 * <ul>
 *   <li>微信：原始请求体字符串（本项目 Third 层用微信 V2，报文是 XML，验签与解密在
 *       {@link IPayNotifyVerifier} 实现里完成）；</li>
 *   <li>支付宝：表单参数 Map。</li>
 * </ul>
 * 这样 Service 层不出现任何 Web/SDK 类型，Controller 只负责"把请求体读成
 * String/Map 再往下传"。</p>
 *
 * <p><b>职责</b>：可信性由 {@link IPayNotifyVerifier} 保证后，本服务只做
 * ①业务校验（单号是否存在、金额是否一致）②幂等（状态机 + 乐观锁）
 * ③状态落库 ④向业务端投递 MQ。验签失败会抛异常，由 Controller 转成"失败"应答让渠道重推。</p>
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
