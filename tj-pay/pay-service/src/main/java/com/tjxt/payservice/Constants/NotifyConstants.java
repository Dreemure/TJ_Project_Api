package com.tjxt.payservice.Constants;

/**
 * 第三方回调（notify）应答协议常量。
 *
 * <p><b>为什么单独建一个常量类</b>：{@code pay-domain} 的 {@code PayConstants} 是
 * 「渠道码 / Redis key」这类跨模块共享的契约，而这里的内容只属于
 * pay-service 的 HTTP 入口层（应答体格式），放进去会把 HTTP 细节泄漏到 domain 层；
 * 同时按项目约定「不要硬编码裸字符串」，所以集中声明。</p>
 *
 * <p><b>应答格式为什么两个渠道不一样</b>：
 * <ul>
 *   <li>支付宝异步通知：<b>要求响应纯文本 {@code success}</b>，返回其它任何内容（含 HTTP 200 的
 *       JSON 包装体）都会被判定为"通知失败"并持续重推。</li>
 *   <li>微信支付 V2（本项目 Third 层选用的版本，见 {@code Third/Config/PayConfig}）：
 *       <b>要求响应 XML</b>，{@code return_code=SUCCESS} 表示已处理；
 *       返回空体 / 非 200 都会被判定为失败并重推。
 *       （老项目用的是 V3，应答是「HTTP 200 + 空体」，与 V2 不兼容，
 *       所以这里必须换成 XML —— 这是本次迁移里唯一一处"故意不符老代码"的应答格式。）</li>
 * </ul>
 * </p>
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
