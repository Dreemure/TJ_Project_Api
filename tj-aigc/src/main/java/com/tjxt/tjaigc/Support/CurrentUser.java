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

    public static LoginUserDTO requireLogin() {
        LoginUserDTO user = UserContext.get();
        if (user == null || user.getUserId() == null || user.getUserId() <= 0) {
            throw new UnauthorizedException("请先登录");
        }
        return user;
    }

    public static long id() {
        return requireLogin().getUserId();
    }

    public static void requireEmployee() {
        LoginUserDTO user = requireLogin();
        if (!"admin".equals(user.getLoginScope()) || !Integer.valueOf(1).equals(user.getType())) {
            throw new ForbiddenException("仅管理端员工可维护知识库");
        }
    }
}
