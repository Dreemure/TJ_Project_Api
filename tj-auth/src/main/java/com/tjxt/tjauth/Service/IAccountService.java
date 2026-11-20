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
    String login(LoginFormDTO loginFormDTO, boolean isStaff);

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

    void logout(String scope, LoginUserDTO principal);

    String refreshToken(String refreshToken, boolean adminSessionRequired);
}
