package com.tjxt.tjauth.Security;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Config.AuthenticationConfig;
import com.tjxt.tjauth.Config.WxMiniappProperties;
import com.tjxt.tjauth.Constants.AuthConstants;
import com.tjxt.tjauth.Model.Entity.AdminSession;
import com.tjxt.tjauth.Service.ILoginRecordService;
import com.tjxt.tjauth.Service.Impl.AccountServiceImpl;
import com.tjxt.tjauth.Service.LoginAttemptGuard;
import com.tjxt.tjauth.Service.WebSessionService;
import com.tjxt.tjauth.Utils.JwtIssuer;
import com.tjxt.tjauth.Utils.RefreshCookieWriter;
import com.tjxt.tjauth.Utils.WxMiniappClient;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.TooManyRequestsException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjcommon.Security.SecurityAudit;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 审计对齐：用真实的监听器 + ProviderManager + PhoneUserDetailsService 打通认证事件链路，
 * 校验每次登录成功/失败只产生一条 SecurityAudit，锁定只由 guard 记 login_locked。
 */
class AuthenticationAuditAlignmentTest {

    private static final String PHONE = "13800010001";
    private static final String RAW_PASSWORD = "123";

    private UserGrpcClient userGrpcClient;
    private JwtIssuer jwtIssuer;
    private ILoginRecordService loginRecordService;
    private WebSessionService webSessionService;
    private RefreshCookieWriter refreshCookieWriter;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private AccountServiceImpl service;
    private AuthenticationEventListener listener;

    private LoginFormDTO form;
    private LoginUserDTO user;
    private AdminSession session;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        userGrpcClient = mock(UserGrpcClient.class);
        jwtIssuer = mock(JwtIssuer.class);
        loginRecordService = mock(ILoginRecordService.class);
        webSessionService = mock(WebSessionService.class);
        refreshCookieWriter = mock(RefreshCookieWriter.class);

        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        AuthProperties authProperties = new AuthProperties();
        LoginAttemptGuard loginAttemptGuard = new LoginAttemptGuard(redisTemplate, authProperties);

        PhoneUserDetailsService userDetailsService = new PhoneUserDetailsService(userGrpcClient);
        DaoAuthenticationProvider provider = new TjDaoAuthenticationProvider(userDetailsService,
                new LegacyPasswordEncoder());
        provider.afterPropertiesSet();

        listener = new AuthenticationEventListener();
        AuthenticationConfig config = new AuthenticationConfig();
        ApplicationEventPublisher dispatcher = event -> {
            if (event instanceof AuthenticationSuccessEvent success) {
                listener.onSuccess(success);
            } else if (event instanceof AbstractAuthenticationFailureEvent failure) {
                listener.onFailure(failure);
            }
        };
        AuthenticationManager providerManager = config.authenticationManager(provider,
                config.authenticationEventPublisher(dispatcher));

        service = new AccountServiceImpl(jwtIssuer, userGrpcClient, providerManager, loginRecordService,
                authProperties, refreshCookieWriter, webSessionService, mock(WxMiniappClient.class),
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
    void recordsSingleSuccessForPasswordLogin() {
        when(userGrpcClient.queryUserDetail(any(LoginFormDTO.class), eq(false))).thenReturn(user);
        givenLoginSucceeds();

        try (MockedStatic<SecurityAudit> audit = mockStatic(SecurityAudit.class)) {
            assertEquals("access-token", service.login(form, false, null));

            audit.verify(() -> SecurityAudit.loginSucceeded(PHONE, 42L), times(1));
            audit.verify(() -> SecurityAudit.loginFailed(anyString()), never());
            audit.verify(() -> SecurityAudit.loginLocked(anyString(), anyInt()), never());
        }
    }

    @Test
    void recordsSingleFailureForWrongPassword() {
        when(userGrpcClient.queryUserDetail(any(LoginFormDTO.class), eq(false))).thenReturn(null);

        try (MockedStatic<SecurityAudit> audit = mockStatic(SecurityAudit.class)) {
            assertThrows(BadRequestException.class, () -> service.login(form, false, null));

            audit.verify(() -> SecurityAudit.loginFailed(PHONE), times(1));
            audit.verify(() -> SecurityAudit.loginSucceeded(anyString(), any()), never());
            audit.verify(() -> SecurityAudit.loginLocked(anyString(), anyInt()), never());
        }
        // 失败计数也只记一次
        verify(valueOperations).increment(anyString());
    }

    @Test
    void verificationCodeLoginGoesThroughAuthenticationAndAuditsOnce() {
        form.setType(2);
        form.setPassword("123456");
        when(userGrpcClient.queryUserDetail(any(LoginFormDTO.class), eq(false))).thenReturn(user);
        givenLoginSucceeds();

        try (MockedStatic<SecurityAudit> audit = mockStatic(SecurityAudit.class)) {
            service.login(form, false, null);

            ArgumentCaptor<LoginFormDTO> captor = ArgumentCaptor.forClass(LoginFormDTO.class);
            verify(userGrpcClient).queryUserDetail(captor.capture(), eq(false));
            assertEquals(2, captor.getValue().getType().intValue());
            audit.verify(() -> SecurityAudit.loginSucceeded(PHONE, 42L), times(1));
            audit.verify(() -> SecurityAudit.loginFailed(anyString()), never());
        }
    }

    @Test
    void recordsSingleFailureForWrongVerificationCode() {
        form.setType(2);
        form.setPassword("000000");
        when(userGrpcClient.queryUserDetail(any(LoginFormDTO.class), eq(false))).thenReturn(null);

        try (MockedStatic<SecurityAudit> audit = mockStatic(SecurityAudit.class)) {
            assertThrows(BadRequestException.class, () -> service.login(form, false, null));

            ArgumentCaptor<LoginFormDTO> captor = ArgumentCaptor.forClass(LoginFormDTO.class);
            verify(userGrpcClient).queryUserDetail(captor.capture(), eq(false));
            assertEquals(2, captor.getValue().getType().intValue());
            audit.verify(() -> SecurityAudit.loginFailed(PHONE), times(1));
            audit.verify(() -> SecurityAudit.loginSucceeded(anyString(), any()), never());
        }
    }

    @Test
    void recordsSingleFailureWhenGrpcCallDegradesToNull() {
        // UserGrpcClient 对 StatusException/StatusRuntimeException 记日志后返回 null，这是生产中的 gRPC 异常路径
        when(userGrpcClient.queryUserDetail(any(LoginFormDTO.class), eq(false))).thenReturn(null);

        try (MockedStatic<SecurityAudit> audit = mockStatic(SecurityAudit.class)) {
            assertThrows(BadRequestException.class, () -> service.login(form, false, null));

            audit.verify(() -> SecurityAudit.loginFailed(PHONE), times(1));
            audit.verify(() -> SecurityAudit.loginLocked(anyString(), anyInt()), never());
        }
    }

    @Test
    void recordsSingleFailureWhenGrpcErrorEscapesAuthentication() {
        // DaoAuthenticationProvider 会把 UserDetailsService 抛出的任意 Exception 包成
        // InternalAuthenticationServiceException；AuthenticationConfig 为该类型补了失败事件映射，
        // 因此仍由监听器记一条 login_failed
        when(userGrpcClient.queryUserDetail(any(LoginFormDTO.class), eq(false)))
                .thenThrow(new StatusRuntimeException(Status.UNAVAILABLE));

        try (MockedStatic<SecurityAudit> audit = mockStatic(SecurityAudit.class)) {
            assertThrows(BadRequestException.class, () -> service.login(form, false, null));

            audit.verify(() -> SecurityAudit.loginFailed(PHONE), times(1));
            audit.verify(() -> SecurityAudit.loginSucceeded(anyString(), any()), never());
            audit.verify(() -> SecurityAudit.loginLocked(anyString(), anyInt()), never());
        }
        verify(loginRecordService, never()).loginSuccess(anyString(), anyLong());
    }

    @Test
    void lockedAccountAuditsLoginLockedOnlyOnce() {
        when(valueOperations.get(anyString())).thenReturn("5");

        try (MockedStatic<SecurityAudit> audit = mockStatic(SecurityAudit.class)) {
            assertThrows(TooManyRequestsException.class, () -> service.login(form, false, null));

            audit.verify(() -> SecurityAudit.loginLocked(PHONE, 5), times(1));
            audit.verify(() -> SecurityAudit.loginFailed(anyString()), never());
            audit.verify(() -> SecurityAudit.loginSucceeded(anyString(), any()), never());
        }
        // 锁定在认证前短路，既不会调用 user 服务，也不会再记失败
        verifyNoInteractions(userGrpcClient);
        verify(valueOperations, never()).increment(anyString());
    }

    private void givenLoginSucceeds() {
        when(jwtIssuer.isAccountSessionCurrent(user)).thenReturn(true);
        when(webSessionService.create(user, false)).thenReturn(session);
        when(jwtIssuer.issueToken(eq(user), eq(AuthConstants.LOGIN_SCOPE_USER), eq("sess-1"), isNull()))
                .thenReturn("access-token");
        when(jwtIssuer.issueRefreshToken(eq(user), eq(AuthConstants.LOGIN_SCOPE_USER), eq("sess-1"), isNull()))
                .thenReturn("refresh-token");
    }
}
