package com.tjxt.tjaigc.Support;

import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Exceptions.UnauthorizedException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Context.UserContext;

/**
 * 读取网关透传的可信身份。
 */
public final class CurrentUser {
    private CurrentUser() {}

    /**
     * 读取当前用户并校验已登录。
     *
     * @return 通过登录检查的用户信息
     */
    public static LoginUserDTO requireLogin() {
        LoginUserDTO user = UserContext.get();
        if (user == null || user.getUserId() == null || user.getUserId() <= 0) {
            throw new UnauthorizedException("请先登录");
        }
        return user;
    }

    /**
     * 从请求上下文读取当前用户 ID。
     *
     * @return 当前用户 ID
     */
    public static long id() {
        return requireLogin().getUserId();
    }

    /**
     * 读取当前用户并校验员工资格。
     */
    public static void requireEmployee() {
        LoginUserDTO user = requireLogin();
        if (!"admin".equals(user.getLoginScope()) || !Integer.valueOf(1).equals(user.getType())) {
            throw new ForbiddenException("仅管理端员工可维护知识库");
        }
    }
}
