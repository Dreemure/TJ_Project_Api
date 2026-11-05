package com.tjxt.payservice.Service;

import com.tjxt.payservice.Model.Dto.WxNotifyData;

import java.util.Map;

/**
 * 支付回调验签与解析端口，不负责业务落库或消息投递。
 * <p>验签、解密失败必须抛异常；可信但不关心的事件可返回 null。
 * <p>返回数据须提供有效单号、金额和归一化状态，商户身份应与配置一致。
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
