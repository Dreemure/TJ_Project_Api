package com.tjxt.payservice.Third.Config;

import com.alipay.api.AlipayApiException;
import com.ijpay.alipay.AliPayApiConfig;
import com.ijpay.wxpay.WxPayApiConfig;
import com.ijpay.wxpay.WxPayApiConfigKit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * IJPay 的初始化配置。
 *
 * <p><b>为什么需要这个类</b>：IJPay 有两种取凭据的方式 ——
 * <ul>
 *   <li>支付宝：{@code AliPayApi.xxxToResponse(AlipayClient, ...)} 这组重载可以**显式传客户端**，
 *       所以本项目把 {@link AliPayApiConfig} 做成 Bean 注入到 {@code AliPayService}，
 *       全程不依赖静态全局状态（多商户/多线程下更安全）。</li>
 *   <li>微信 V2：{@code WxPayApi.pushOrder(...)} 只接收参数 Map，签名用的商户密钥是从
 *       {@link WxPayApiConfigKit} 的全局配置里取的 —— 这是 IJPay 的设计，
 *       所以这里在启动时注册一次。</li>
 * </ul>
 * </p>
 *
 * <p><b>为什么微信选 V2 而不是 V3</b>：老项目是手写 V3 HTTP（wechatpay-apache-httpclient），
 * 而 IJPay 的 V3 低层方法（{@code v3/v3Execution}）参数多且顺序无法从 jar 里稳定确认；
 * V2 的 {@code pushOrder(boolean, Map)} 入参是纯 Map、响应是 XML（{@code WxPayKit.xmlToMap} 解析），
 * 语义明确且本项目 {@code SignUtils} 已支持 V2 验签。V2 仍被微信支持，扫码支付/查单/退款能力完整；
 * 若将来要升 V3，只需替换本类的 wx 配置与 {@code WxPayService} 的内部实现，接口不变。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
@EnableConfigurationProperties(PayProperties.class)
public class PayConfig {

    /*
     * 【已知行为：没有商户凭据时 pay-service 起不来 —— 这是可接受、也是刻意保留的】
     *
     * 本类在容器启动阶段就会构造 AliPayApiConfig / WxPayApiConfig，而 IJPay 的 builder
     * 会校验 appId 等必填项；凭据缺失时直接抛 "appId 值不能为 null"，导致 pay-service
     * 启动失败并进入重启循环（实测：Caused by java.lang.IllegalArgumentException: appId 值不能为 null）。
     *
     * 为什么不改成"缺凭据也能启动"：
     *   支付服务本来就不可能在没有商户凭据的情况下工作。与其让它"起来了、一调用才失败"，
     *   不如在启动期就把"凭据没配"这件事暴露出来 —— 这类静默失败在本项目里是最难排查的一类问题。
     *
     * 需要它正常启动时，在 Nacos 的 pay-service.yaml（或对应环境变量）里配置：
     *   tj.pay.alipay.app-id / alipay-private-key / alipay-public-key / notify-host ...
     *   tj.pay.wechat.app-id / mch-id / api-key（退款还需要 cert-path）...
     *
     * 本仓库交付时【不附带】商户凭据（由使用方自行申请与配置），
     * 因此开发/演示环境若不涉及真实支付，请不要启动 pay-service。
     */


    private final PayProperties payProperties;

    /**
     * 支付宝客户端配置（公钥模式）。
     */
    @Bean
    public AliPayApiConfig aliPayApiConfig() throws AlipayApiException {
        String serviceUrl = payProperties.getAlipayProtocol() + "://"
                + payProperties.getAlipayGatewayHost() + "/gateway.do";
        AliPayApiConfig config = AliPayApiConfig.builder()
                .setAppId(payProperties.getAlipayAppId())
                .setPrivateKey(payProperties.getAlipayMerchantPrivateKey())
                .setAliPayPublicKey(payProperties.getAlipayPublicKey())
                .setCharset("UTF-8")
                .setSignType(payProperties.getAlipaySignType())
                .setServiceUrl(serviceUrl)
                // 必须用 build(appId, privateKey, publicKey) 显式构建：无参 build() 不会初始化客户端
                .build(payProperties.getAlipayAppId(),
                        payProperties.getAlipayMerchantPrivateKey(),
                        payProperties.getAlipayPublicKey());
        log.info("支付宝支付已初始化：appId={}, gateway={}", payProperties.getAlipayAppId(), serviceUrl);
        return config;
    }

    /**
     * 微信支付 V2 配置，并注册到 IJPay 的全局配置（{@code pushOrder} 签名时要用）。
     */
    @Bean
    public WxPayApiConfig wxPayApiConfig() {
        WxPayApiConfig config = WxPayApiConfig.builder()
                .appId(payProperties.getWechatAppId())
                .mchId(payProperties.getWechatMchId())
                .apiKey(payProperties.getWechatApiKey())
                .build();
        WxPayApiConfigKit.putApiConfig(config);
        log.info("微信支付已初始化：appId={}, mchId={}", payProperties.getWechatAppId(), payProperties.getWechatMchId());
        return config;
    }
}
