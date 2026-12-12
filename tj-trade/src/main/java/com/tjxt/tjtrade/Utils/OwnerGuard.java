package com.tjxt.tjtrade.Utils;

import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.UserContext;

import java.util.Objects;

/**
 * <p>
 * 资源归属校验：按当前登录用户判断订单、退款等资源是否可访问。
 * </p>
 * <p>不存在与不属于自己统一按"资源不存在"处理，避免编号被用来枚举。</p>
 */
public final class OwnerGuard {

    private OwnerGuard() {
    }

    /**
     * 要求资源属于当前登录用户。
     *
     * @param ownerUserId 资源所属用户的 id
     * @param message     不属于当前用户时抛出的提示（沿用调用方的"不存在"文案）
     */
    public static void requireOwner(Long ownerUserId, String message) {
        Long userId = UserContext.getUser();
        if (userId == null || !Objects.equals(userId, ownerUserId)) {
            throw new BadRequestException(message);
        }
    }
}
