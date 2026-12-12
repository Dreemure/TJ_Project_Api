package com.tjxt.tjtrade.Utils;

import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.UserContext;

import java.util.Objects;

/**
 * <p>
 * 资源归属校验：按当前登录用户判断订单、退款等资源是否可访问。
 * </p>
 * <p>不存在与不属于自己统一按"资源不存在"处理，避免编号被用来枚举。</p>
 * <p>判定与拒绝分开：{@link #canAccess} 是纯函数，{@link #requireOwner} 负责取上下文和抛异常。</p>
 */
public final class OwnerGuard {

    private OwnerGuard() {
    }

    /**
     * 纯判定：给定"当前用户"和"资源属主"，判断是否允许访问。
     * <p>不读 ThreadLocal、不抛异常，便于单独测试和组合。</p>
     *
     * @param currentUserId 当前登录用户 id，null 表示未登录
     * @param ownerUserId   资源所属用户 id
     * @return 两者相等时返回 true
     */
    public static boolean canAccess(Long currentUserId, Long ownerUserId) {
        return currentUserId != null && Objects.equals(currentUserId, ownerUserId);
    }

    /**
     * 命令外壳：从请求上下文取当前用户，不属于该用户时拒绝。
     *
     * @param ownerUserId 资源所属用户的 id
     * @param message     不属于当前用户时抛出的提示（沿用调用方的"不存在"文案）
     */
    public static void requireOwner(Long ownerUserId, String message) {
        if (!canAccess(UserContext.getUser(), ownerUserId)) {
            throw new BadRequestException(message);
        }
    }
}

/*
原实现（保留参考）：
package com.tjxt.tjtrade.Utils;

import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.UserContext;

import java.util.Objects;

public final class OwnerGuard {

    private OwnerGuard() {
    }

    public static void requireOwner(Long ownerUserId, String message) {
        Long userId = UserContext.getUser();
        if (userId == null || !Objects.equals(userId, ownerUserId)) {
            throw new BadRequestException(message);
        }
    }
}
*/
