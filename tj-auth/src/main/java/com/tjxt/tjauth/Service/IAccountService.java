package com.tjxt.tjauth.Service;

import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;

import com.tjxt.tjauth.Model.Dto.WxLoginFormDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;

/**
 * <p>
 * 账号表，平台内所有用户的账号、密码信息 服务类
 * </p>
 */
public interface IAccountService {
    /**
     * 登录账号。
     *
     * @param loginFormDTO 调用方传入的登录表单数据
     * @param isStaff 是否isstaff
     * @param dpopJkt DPoP 客户端公钥指纹（令牌绑定 cnf.jkt）；未绑定时为 {@code null}
     * @return 生成或查询得到的账号文本
     */
    String login(LoginFormDTO loginFormDTO, boolean isStaff, String dpopJkt);

    /**
     * 小程序登录（微信一键登录 / 手机号一键登录）。
     *
     * @param form 小程序登录表单（type 决定用 code 还是 phoneCode）
     * @return access token
     */
    String wxLogin(WxLoginFormDTO form);

    /**
     * 将微信登录凭证绑定到当前学生账号。
     *
     * @param form   包含 {@code wx.login()} code 的表单
     * @param userId 当前已登录学生账号
     * @throws com.tjxt.tjcommon.Exceptions.BadRequestException code 无效或账号已被其他微信绑定
     */
    void bindWxOpenid(WxLoginFormDTO form, Long userId);

    /**
     * 注销登录会话并处理续期凭证。
     *
     * @param scope 登录范围，用于区分管理端和学生端会话
     * @param principal 调用方传入的登录用户数据
     */
    void logout(String scope, LoginUserDTO principal);

    /**
     * 刷新令牌。
     *
     * @param refreshToken 续期令牌
     * @param adminSessionRequired 是否管理端会话required
     * @param dpopJkt 本次请求 DPoP proof 的客户端公钥指纹；必须与 refresh token 的绑定一致
     * @return 生成或查询得到的令牌
     */
    String refreshToken(String refreshToken, boolean adminSessionRequired, String dpopJkt);
}
