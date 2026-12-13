package com.tjxt.tjauth.Model.Dto;

import lombok.Data;

/**
 * 微信登录表单：type=3 使用 code，type=4 使用 phoneCode。
 * <p>两个 code 来自不同授权接口，不能混用；Java 侧限制见 docs/security/authentication.md。
 */
@Data
public class WxLoginFormDTO {

    /**
     * 登录方式。
     * <p>3 = 微信一键登录；4 = 手机号一键登录。
     * 沿用 {@code LoginFormDTO.type} 的编号风格（1 密码、2 验证码），不与它们冲突。
     */
    private Integer type;

    /** {@code wx.login()} 返回的 code，5 分钟有效且**只能用一次** */
    private String code;

    /** {@code getPhoneNumber} 回调返回的 code，同样一次性 */
    private String phoneCode;

    /**
     * 是否记住我（决定 refresh token 的 Cookie 有效期）。
     * <p>小程序端没有 Cookie，该字段仅用于保持与学生端一致的 token 签发逻辑。
     */
    private Boolean rememberMe;
}
