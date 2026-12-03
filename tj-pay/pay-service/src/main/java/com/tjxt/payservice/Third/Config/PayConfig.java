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
 * 初始化 IJPay：支付宝客户端以 Bean 显式注入，微信 V2 配置注册到 WxPayApiConfigKit。
 * <p>微信配置为进程级全局状态，当前按单商户使用。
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
     * @return 阿里云支付api配置
     * @throws AlipayApiException 发生该类型的底层操作失败时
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
     * @return 微信支付api配置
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
