package com.tjxt.payservice.Third.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 支付渠道配置（前缀 {@code tj.pay}）。
 *
 * <p><b>为什么是扁平的字段名</b>：Nacos 的 {@code pay-service.yaml} 里已经按
 * {@code tj.pay.alipay-app-id} / {@code tj.pay.wechat-app-id} / {@code tj.pay.wechat-mch-id}
 * 的扁平风格声明了（老项目用的是嵌套的 {@code tj.pay.ali.*} / {@code tj.pay.wx.*}），
 * 这里跟随已就绪的配置，避免同一个配置出现两种路径。</p>
 *
 * <p><b>私钥/apiKey 一律从环境变量注入</b>（yaml 里用 {@code ${ENV:}} 占位），不要写进代码库。</p>
 */
@Data
@ConfigurationProperties(prefix = "tj.pay")
public class PayProperties {

    /**
     * 支付回调的对外域名前缀（第三方要能访问到）。
     * <p>拼接规则与老项目一致：{@code notifyHost + "/notify/" + 渠道编码}。</p>
     */
    private String notifyHost;

    // ==================== 支付宝（公钥模式） ====================

    /** 应用 appId */
    private String alipayAppId;

    /** 应用私钥（PKCS8，不含头尾） */
    private String alipayMerchantPrivateKey;

    /** 支付宝公钥（不是应用公钥，是最容易配错的一项） */
    private String alipayPublicKey;

    /** 签名算法，默认 RSA2 */
    private String alipaySignType = "RSA2";

    /** 网关协议，默认 https */
    private String alipayProtocol = "https";

    /** 网关域名，默认 openapi.alipay.com（沙箱环境需改） */
    private String alipayGatewayHost = "openapi.alipay.com";

    // ==================== 微信支付（V2） ====================

    /** 公众号/小程序 appId */
    private String wechatAppId;

    /** 商户号 */
    private String wechatMchId;

    /** APIv2 密钥（V2 接口用它做 MD5/HMAC-SHA256 签名，不是 APIv3 密钥） */
    private String wechatApiKey;

    /** 交易类型，默认 NATIVE（扫码支付） */
    private String wechatTradeType = "NATIVE";

    /**
     * 商户 API 证书路径（apiclient_cert.p12）。
     * <p>微信 <b>V2 退款接口必须带商户证书</b>（下单/查单不需要）。没配它会退不了款，
     * 所以 {@code WxPayService} 在缺证书时抛出明确的业务异常，而不是发一个注定失败的请求。</p>
     */
    private String wechatCertPath;

    /** 商户证书密码，默认就是商户号（微信的约定） */
    private String wechatCertPassword;

    /**
     * 下单时上报的终端 IP。
     * <p>微信 V2 统一下单的必填项，不参与风控校验，但缺失会被拒。</p>
     */
    private String wechatSpbillCreateIp = "127.0.0.1";
}
