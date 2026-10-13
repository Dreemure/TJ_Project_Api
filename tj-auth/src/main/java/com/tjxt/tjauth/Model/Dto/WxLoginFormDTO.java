package com.tjxt.tjauth.Model.Dto;

import lombok.Data;

/**
 * 小程序登录请求。
 *
 * <p>支持两种登录方式，由 {@link #type} 区分：
 * <ul>
 *   <li>{@code type = 3} —— **微信一键登录**：只传 {@code code}（来自 {@code wx.login()}）。
 *       服务端拿 code 换 openid，用于识别"这是同一个微信用户"。</li>
 *   <li>{@code type = 4} —— **手机号一键登录**：传 {@code code} + {@code phoneCode}
 *       （来自 {@code <button open-type="getPhoneNumber">} 的回调）。
 *       服务端换出手机号，再按手机号找/建账号。</li>
 * </ul>
 *
 * <h3>为什么把 phoneCode 与 code 分开</h3>
 * <p>它们是**两次不同的微信调用**：{@code code} 换 openid（标识"哪个微信用户"），
 * {@code phoneCode} 换手机号（标识"哪个手机号"）。前端一次可能只拿到其中一个，
 * 所以分开传，服务端按 type 决定要不要用 phoneCode。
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
