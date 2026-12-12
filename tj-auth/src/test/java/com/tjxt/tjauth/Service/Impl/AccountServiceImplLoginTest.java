package com.tjxt.tjauth.Service.Impl;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Config.WxMiniappProperties;
import com.tjxt.tjauth.Constants.AuthConstants;
import com.tjxt.tjauth.Model.Entity.AdminSession;
import com.tjxt.tjauth.Security.LoginUserDetails;
import com.tjxt.tjauth.Service.ILoginRecordService;
import com.tjxt.tjauth.Service.LoginAttemptGuard;
import com.tjxt.tjauth.Service.WebSessionService;
import com.tjxt.tjauth.Utils.JwtIssuer;
import com.tjxt.tjauth.Utils.RefreshCookieWriter;
import com.tjxt.tjauth.Utils.WxMiniappClient;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 登录编排：凭据校验交给 AuthenticationManager，成功后仍走原有 token 签发；
 * 失败时映射为统一的业务错误，不向外区分账号不存在 / 密码错误 / 账号禁用。
 */
class AccountServiceImplLoginTest {

    private static final String PHONE = "13800010001";
    private static final String RAW_PASSWORD = "123";

    private JwtIssuer jwtIssuer;
    private UserGrpcClient userGrpcClient;
    private AuthenticationManager authenticationManager;
    private ILoginRecordService loginRecordService;
    private RefreshCookieWriter refreshCookieWriter;
    private WebSessionService webSessionService;
    private LoginAttemptGuard loginAttemptGuard;
    private AccountServiceImpl service;

    private LoginFormDTO form;
    private LoginUserDTO user;
    private AdminSession session;

    @BeforeEach
    void setUp() {
        jwtIssuer = mock(JwtIssuer.class);
        userGrpcClient = mock(UserGrpcClient.class);
        authenticationManager = mock(AuthenticationManager.class);
        loginRecordService = mock(ILoginRecordService.class);
        refreshCookieWriter = mock(RefreshCookieWriter.class);
        webSessionService = mock(WebSessionService.class);
        loginAttemptGuard = mock(LoginAttemptGuard.class);
        service = new AccountServiceImpl(jwtIssuer, userGrpcClient, authenticationManager, loginRecordService,
                new AuthProperties(), refreshCookieWriter, webSessionService, mock(WxMiniappClient.class),
                new WxMiniappProperties(), loginAttemptGuard, mock(com.tjxt.tjauth.Mapper.PrivilegeMapper.class));

        form = new LoginFormDTO();
        form.setType(1);
        form.setCellPhone(PHONE);
        form.setPassword(RAW_PASSWORD);
        form.setRememberMe(false);

        user = new LoginUserDTO();
        user.setUserId(42L);
        user.setType(2);
        user.setRoleId(2L);
        user.setRoleName("student");

        session = new AdminSession();
        session.setId("sess-1");
        session.setUserId(42L);
        session.setExpiresAt(System.currentTimeMillis() + 3_600_000L);
    }

    @Test
    void logsInThroughAuthenticationManager() {
        givenCredentialsAccepted();

        String accessToken = service.login(form, false, null);

        assertEquals("access-token", accessToken);
        ArgumentCaptor<Authentication> captor = ArgumentCaptor.forClass(Authentication.class);
        verify(authenticationManager).authenticate(captor.capture());
        assertEquals(PHONE, captor.getValue().getPrincipal());
        assertEquals(RAW_PASSWORD, captor.getValue().getCredentials());
        verify(loginAttemptGuard).clear(PHONE);
        verify(loginAttemptGuard, never()).recordFailure(anyString());
        verify(loginRecordService).loginSuccess(PHONE, 42L);
        verify(refreshCookieWriter).write(AuthConstants.REFRESH_HEADER, "refresh-token", -1);
        verify(userGrpcClient, never()).queryUserDetail(any(), eq(false));
    }

    @Test
    void keepsDpopBindingAndAdminScope() {
        when(authenticationManager.authenticate(any(Authentication.class))).thenReturn(authenticatedToken());
        when(jwtIssuer.isAccountSessionCurrent(user)).thenReturn(true);
        when(webSessionService.create(user, true)).thenReturn(session);
        when(jwtIssuer.issueToken(eq(user), eq(AuthConstants.LOGIN_SCOPE_ADMIN), eq("sess-1"), eq("jkt-abc")))
                .thenReturn("access-token");
        when(jwtIssuer.issueRefreshToken(eq(user), eq(AuthConstants.LOGIN_SCOPE_ADMIN), eq("sess-1"), eq("jkt-abc")))
                .thenReturn("refresh-token");

        String accessToken = service.login(form, true, "jkt-abc");

        assertEquals("access-token", accessToken);
        verify(jwtIssuer).issueToken(user, AuthConstants.LOGIN_SCOPE_ADMIN, "sess-1", "jkt-abc");
        verify(refreshCookieWriter).write(AuthConstants.ADMIN_REFRESH_HEADER, "refresh-token", -1);
    }

    @Test
    void rejectsBadCredentialsWithUniformError() {
        when(authenticationManager.authenticate(any(Authentication.class)))
                .thenThrow(new BadCredentialsException("bad credentials"));

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> service.login(form, false, null));

        assertEquals(400, exception.getCode());
        assertEquals("登录信息有误", exception.getMessage());
        verify(loginAttemptGuard).recordFailure(PHONE);
        verify(loginAttemptGuard, never()).clear(anyString());
        verifyNoInteractions(loginRecordService);
        verifyNoInteractions(jwtIssuer);
    }

    @Test
    void rejectsDisabledAccountWithSameError() {
        when(authenticationManager.authenticate(any(Authentication.class)))
                .thenThrow(new DisabledException("disabled"));

        BadRequestException exception = assertThrows(BadRequestException.class,
                () -> service.login(form, false, null));

        // 与密码错误同一错误码/文案，避免通过提示判断账号状态
        assertEquals(400, exception.getCode());
        assertEquals("登录信息有误", exception.getMessage());
        verify(loginAttemptGuard).recordFailure(PHONE);
        verifyNoInteractions(loginRecordService);
    }

    @Test
    void doesNotCallProviderWithoutAccountIdentifier() {
        form.setCellPhone(null);
        form.setUsername(null);

        assertThrows(BadRequestException.class, () -> service.login(form, false, null));

        verifyNoInteractions(authenticationManager);
        verify(loginAttemptGuard).recordFailure(null);
    }

    private void givenCredentialsAccepted() {
        when(authenticationManager.authenticate(any(Authentication.class))).thenReturn(authenticatedToken());
        when(jwtIssuer.isAccountSessionCurrent(user)).thenReturn(true);
        when(webSessionService.create(user, false)).thenReturn(session);
        when(jwtIssuer.issueToken(eq(user), eq(AuthConstants.LOGIN_SCOPE_USER), eq("sess-1"), isNull()))
                .thenReturn("access-token");
        when(jwtIssuer.issueRefreshToken(eq(user), eq(AuthConstants.LOGIN_SCOPE_USER), eq("sess-1"), isNull()))
                .thenReturn("refresh-token");
    }

    private Authentication authenticatedToken() {
        LoginUserDetails details = LoginUserDetails.remoteVerified(PHONE, user);
        return new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities());
    }
}
