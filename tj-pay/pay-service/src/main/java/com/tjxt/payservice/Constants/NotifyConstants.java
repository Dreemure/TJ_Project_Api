package com.tjxt.payservice.Constants;

/**
 * 第三方回调应答常量：微信 V2 使用 XML，支付宝使用纯文本。
 * <p>成功应答必须符合渠道协议，处理失败应允许渠道重试。
 */
public interface NotifyConstants {

    /** 支付宝异步通知的「已处理」应答体（纯文本，不带引号） */
    String ALI_NOTIFY_SUCCESS = "success";

    /** 微信 V2 应答：处理成功 */
    String WX_RETURN_SUCCESS = "SUCCESS";

    /** 微信 V2 应答：处理失败（渠道会重推） */
    String WX_RETURN_FAIL = "FAIL";

    /** 微信 V2 成功应答里固定的 return_msg，与官方示例保持一致 */
    String WX_RETURN_MSG_OK = "OK";

    /**
     * 微信 V2 应答 XML 模板。
     *
     * <p>字段顺序与官方示例一致（return_code 在前）；内容用 CDATA 包裹，
     * 避免失败原因里的 {@code &}/{@code <} 让渠道侧解析失败。</p>
     */
    String WX_REPLY_TEMPLATE =
            "<xml><return_code><![CDATA[%s]]></return_code><return_msg><![CDATA[%s]]></return_msg></xml>";

    /** CDATA 结束标记，需要从文本中切断，否则会提前闭合 CDATA 段 */
    String CDATA_END = "]]>";
}
