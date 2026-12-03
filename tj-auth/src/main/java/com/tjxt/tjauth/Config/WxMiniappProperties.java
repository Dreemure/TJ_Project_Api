package com.tjxt.tjauth.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 微信小程序配置，绑定 tj.wx.miniapp。
 * <p>凭据由部署环境提供，未配置时拒绝调用微信接口。
 *
 * @author Dream
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.wx.miniapp")
public class WxMiniappProperties {

    /** 小程序 AppID（微信公众平台 → 开发设置） */
    private String appid;

    /**
     * 小程序 AppSecret。
     * <p> 只应通过环境/Nacos 下发，不要提交进版本库。
     */
    private String appSecret;

    /**
     * code2session 接口地址。
     * <p>做成可配是为了**可在测试环境指向 mock**，不必为了联调改代码。
     */
    private String code2SessionUrl = "https://api.weixin.qq.com/sns/jscode2session";

    /** 获取小程序 access_token 的接口地址。 */
    private String accessTokenUrl = "https://api.weixin.qq.com/cgi-bin/token";

    /** 获取用户手机号的接口地址。 */
    private String phoneNumberUrl = "https://api.weixin.qq.com/wxa/business/getuserphonenumber";

    /**
     * 是否已配置好凭据。
     *
     * <p>调用方应先用它判断：未配置时抛"服务端未配置微信登录"这类**说得清**的错误，
     * 而不是发一个注定失败的请求。
     * @return 满足该校验条件时为 {@code true}
     */
    public boolean isConfigured() {
        return appid != null && !appid.isBlank()
                && appSecret != null && !appSecret.isBlank();
    }
}
