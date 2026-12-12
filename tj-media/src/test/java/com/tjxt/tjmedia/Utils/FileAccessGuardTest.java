package com.tjxt.tjmedia.Utils;

import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Utils.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 文件删除的归属校验：员工可删全部；其他人只能删自己的；无归属（NULL）的仅员工可删。
 */
class FileAccessGuardTest {

    private final FileAccessGuard guard = new FileAccessGuard();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
        UserContext.removeUser();
    }

    @Test
    void ownerCanDeleteOwnFile() {
        login(7L);
        assertThatCode(() -> guard.requireDelete(7L)).doesNotThrowAnyException();
    }

    @Test
    void otherUserCannotDeleteFile() {
        login(8L);
        assertThatThrownBy(() -> guard.requireDelete(7L))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("无权删除该文件");
    }

    @Test
    void staffCanDeleteAnyFile() {
        login(1L, "ROLE_STAFF");
        assertThatCode(() -> guard.requireDelete(2L)).doesNotThrowAnyException();
    }

    @Test
    void nullOwnerCanOnlyBeDeletedByStaff() {
        login(8L);
        assertThatThrownBy(() -> guard.requireDelete(null))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("无权删除该文件");

        login(1L, "ROLE_STAFF");
        assertThatCode(() -> guard.requireDelete(null)).doesNotThrowAnyException();
    }

    @Test
    void anonymousCannotDeleteFile() {
        assertThatThrownBy(() -> guard.requireDelete(null))
                .isInstanceOf(ForbiddenException.class)
                .hasMessage("请先登录");
    }

    private static void login(Long userId, String... roles) {
        UserContext.setUser(userId);
        List<SimpleGrantedAuthority> authorities =
                Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(userId, null, authorities));
    }
}
