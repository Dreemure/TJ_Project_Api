package com.tjxt.tjauth.Service;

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

    void logout();

    String refreshToken(String refreshToken, boolean adminSessionRequired);
}
