package com.tjxt.payservice.Service;

import com.tjxt.payservice.Model.Dto.WxNotifyData;

import java.util.Map;

/**
 * 第三方支付回调的「验签 + 解析」端口。
 *
 * <p><b>为什么业务层需要这个接口</b>：回调入口必须做安全校验（微信 V2 的 {@code sign}、
 * 支付宝的 RSA2 签名），而校验所需的密钥、算法、报文格式（微信 V2 是 XML、退款通知的
 * {@code req_info} 还要 AES 解密）全部属于第三方对接细节。业务层只关心
 * "这条回调是否可信、对应哪个单、金额多少、什么状态"，所以在这里定义端口，
 * 校验细节收在实现里，业务层不依赖任何渠道 SDK。</p>
 *
 * <p><b>本项目实现</b>：{@code com.tjxt.payservice.Service.Impl.PayNotifyVerifier}
 * （IJPay 2.8.4：微信 V2 走 {@code WxPayKit.xmlToMap} + {@code WxPayKit.verifyNotify}
 * 与退款 {@code req_info} 的 AES 解密；支付宝走 {@code AlipaySignature.rsaCheckV1}）。</p>
 *
 * <p><b>与老项目的差异</b>：老项目的 {@code NotifyServiceImpl} 直接依赖
 * {@code wechatpay-apache-httpclient}（{@code CertificatesManager}/{@code NotificationHandler}）
 * 与 {@code alipay-easysdk}（{@code Factory.Payment.Common().verifyNotify}），
 * 并把校验写在 Service 里；本项目这两个 SDK 都不在 pay-service 的依赖里
 * （改用 IJPay），因此按依赖倒置把校验抽到本接口。</p>
 *
 * <h3>实现契约（实现方必须遵守，业务层按此假设编写）</h3>
 * <ol>
 *   <li><b>验签/解密失败必须抛异常</b>（例如 {@code BadRequestException}），
 *       不能返回 null —— 异常会让应答变成"失败"，渠道会重推，便于渠道侧自愈；
 *       静默忽略会让伪造请求与真实请求无法区分。</li>
 *   <li><b>验签通过但事件类型不关心时返回 {@code null}</b>（例如非支付成功的通知）。
 *       业务层会正常应答"成功"但不做任何处理，与老代码一致（否则渠道会无意义地重推）。</li>
 *   <li><b>解析出的必填字段（支付单号、金额）不允许为 null 的场合</b>，
 *       请返回 null 或抛异常由业务层兜底；业务层对 null 会按"通知参数非法"处理。</li>
 * </ol>
 *
 * <h3>实现要点（本项目选型：IJPay 2.8.4 + 微信 V2）</h3>
 * <ul>
 *   <li>微信支付通知：{@code WxPayKit.xmlToMap(body)} 得到参数 Map，
 *       用 {@code WxPayKit.verifyNotify(map, payProperties.getWechatApiKey(), SignType.MD5)} 验签，
 *       再取 {@code out_trade_no}/{@code total_fee}/{@code time_end}；
 *       只有 {@code return_code=SUCCESS && result_code=SUCCESS} 才返回非 null。</li>
 *   <li>微信退款通知：同样验签；{@code req_info} 需要用 APIv2 密钥做 AES-256-ECB 解密后再取
 *       {@code out_refund_no}/{@code refund_status}/{@code refund_fee}，
 *       {@code refund_status} 按 SUCCESS→{@link com.tjxt.payservice.Third.Model.RefundStatus#SUCCESS}、
 *       CHANGE/REFUNDCLOSE→{@code FAILED}、其它→{@code UN_KNOWN} 归一。</li>
 *   <li>支付宝通知：用 {@code AlipaySignature.rsaCheckV1(params, payProperties.getAlipayPublicKey(),
 *       "UTF-8", payProperties.getAlipaySignType())} 验签（IJPay 的 {@code AliPayApiConfig}
 *       里已有公钥），验签失败抛异常，返回 {@code true} 表示可信。</li>
 *   <li>校验 {@code appid}/{@code mch_id}（微信）与 {@code app_id}（支付宝）是否与本服务配置一致，
 *       可进一步拦掉"签名合法但不属于本商户"的通知。</li>
 * </ul>
 *
 * <p><b>职责边界</b>：本接口只做"可信性 + 字段解析"，不做任何业务校验（金额是否等于支付单、
 * 是否重复通知）与状态落库、消息投递 —— 那些是 {@code INotifyService} 的职责。</p>
 */
public interface IPayNotifyVerifier {

    /**
     * 校验并解析微信支付成功通知。
     *
     * @param body 微信 POST 的原始请求体（XML 字符串）
     * @return 归一化后的通知数据；验签通过但事件不是"支付成功"时返回 {@code null}
     * @throws RuntimeException 验签失败/报文无法解析时抛出（业务层据此应答失败）
     */
    WxNotifyData parseWxPayNotify(String body);

    /**
     * 校验并解密、解析微信退款结果通知。
     *
     * @param body 微信 POST 的原始请求体（XML 字符串）
     * @return 归一化后的通知数据；不关心的事件类型时返回 {@code null}
     * @throws RuntimeException 验签或解密失败时抛出
     */
    WxNotifyData parseWxRefundNotify(String body);

    /**
     * 校验支付宝异步通知的签名。
     *
     * @param params 支付宝 POST 的表单参数（含 sign / sign_type）
     * @return {@code true} 表示签名有效，可以继续处理
     * @throws RuntimeException 验签过程本身出错（如密钥未配置）时抛出
     */
    boolean verifyAliPayNotify(Map<String, String> params);
}
