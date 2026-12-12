package com.tjxt.tjtrade.Utils;

import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 资源归属校验。
 */
class OwnerGuardTest {

    @AfterEach
    void tearDown() {
        UserContext.removeUser();
    }

    @Test
    void allowsOwner() {
        UserContext.setUser(1001L);

        assertThatCode(() -> OwnerGuard.requireOwner(1001L, "退款申请不存在"))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsOtherUser() {
        UserContext.setUser(1001L);

        assertThatThrownBy(() -> OwnerGuard.requireOwner(1002L, "退款申请不存在"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("退款申请不存在");
    }

    @Test
    void rejectsAnonymous() {
        assertThatThrownBy(() -> OwnerGuard.requireOwner(1001L, "退款申请不存在"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void canAccessIsPure() {
        assertThat(OwnerGuard.canAccess(1001L, 1001L)).isTrue();
        assertThat(OwnerGuard.canAccess(1001L, 1002L)).isFalse();
        assertThat(OwnerGuard.canAccess(null, 1001L)).isFalse();
    }
}
