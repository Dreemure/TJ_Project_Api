package com.tjxt.tjauth.Security;

import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 手机号 → user 服务：登录表单通过 {@link LoginCredentialContext} 传给 UserDetailsService，
 * 用户服务返回的失败（null）统一转成账号不存在。
 */
class PhoneUserDetailsServiceTest {

    private static final String PHONE = "13800010001";

    private final UserGrpcClient userGrpcClient = mock(UserGrpcClient.class);
    private final PhoneUserDetailsService service = new PhoneUserDetailsService(userGrpcClient);

    @Test
    void wrapsUserReturnedByUserService() {
        LoginUserDTO user = user(7L);
        when(userGrpcClient.queryUserDetail(any(LoginFormDTO.class), eq(true))).thenReturn(user);
        LoginFormDTO form = form();

        try (LoginCredentialContext.Scope ignored = LoginCredentialContext.bind(form, true)) {
            var details = assertInstanceOf(LoginUserDetails.class, service.loadUserByUsername(PHONE));

            assertSame(user, details.getLoginUser());
            assertEquals(PHONE, details.getUsername());
            assertTrue(details.isRemoteVerified());
            assertFalse(details.hasPasswordHash());
            verify(userGrpcClient).queryUserDetail(form, true);
        }
    }

    @Test
    void treatsNullUserAsUnknownAccount() {
        when(userGrpcClient.queryUserDetail(any(LoginFormDTO.class), eq(false))).thenReturn(null);

        try (LoginCredentialContext.Scope ignored = LoginCredentialContext.bind(form(), false)) {
            assertThrows(UsernameNotFoundException.class, () -> service.loadUserByUsername(PHONE));
        }
    }

    @Test
    void refusesToRunOutsideLoginFlow() {
        assertThrows(IllegalStateException.class, () -> service.loadUserByUsername(PHONE));
    }

    private LoginFormDTO form() {
        LoginFormDTO form = new LoginFormDTO();
        form.setType(1);
        form.setCellPhone(PHONE);
        form.setPassword("123");
        return form;
    }

    private LoginUserDTO user(Long userId) {
        LoginUserDTO user = new LoginUserDTO();
        user.setUserId(userId);
        user.setType(1);
        user.setRoleId(1L);
        user.setRoleName("admin");
        return user;
    }
}
