package com.tjxt.tjauth.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 微信小程序配置属性。
 *
 * <p>绑定 Nacos 中 {@code auth-service.yaml} 的 {@code tj.wx.miniapp.*}。
 * 之所以单独一个类而不是塞进 {@link AuthProperties}：这是**对接第三方平台**的凭据，
 * 与本站的认证策略（JWT、白名单）不是一类东西；混在一起会让"哪些配置来自微信、
 * 哪些是我们自己的"分不清，换 appid 时也容易漏改。
 *
 * <h3>⚠️ 关于 appSecret 的存放</h3>
 * <p>这里**不在代码或配置文件里写死** appid/appSecret —— 它们由部署环境通过
 * Nacos 下发（或环境变量注入）。本类只声明字段，{@link #isConfigured()}
 * 用来在未配置时给出**明确报错**，而不是让请求带着空 appid 去调微信、
 * 拿到一个看不懂的 {@code errcode 40013}。
 *
 * <p>生产环境建议把 appSecret 放密钥管理服务（Vault/KMS）并只在部署时下发，
 * 与 {@code docker/tls} 下的私钥同一处理原则。
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.wx.miniapp")
public class WxMiniappProperties {

    /** 小程序 AppID（微信公众平台 → 开发设置） */
    private String appid;

    /**
     * 小程序 AppSecret。
     * <p>⚠️ 只应通过环境/Nacos 下发，不要提交进版本库。
     */
    private String appSecret;

    /**
     * code2session 接口地址。
     * <p>做成可配是为了**可在测试环境指向 mock**，不必为了联调改代码。
     */
    private String code2SessionUrl = "https://api.weixin.qq.com/sns/jscode2session";

    /**
     * 是否已配置好凭据。
     *
     * <p>调用方应先用它判断：未配置时抛"服务端未配置微信登录"这类**说得清**的错误，
     * 而不是发一个注定失败的请求。
     */
    public boolean isConfigured() {
        return appid != null && !appid.isBlank()
                && appSecret != null && !appSecret.isBlank();
    }
}
