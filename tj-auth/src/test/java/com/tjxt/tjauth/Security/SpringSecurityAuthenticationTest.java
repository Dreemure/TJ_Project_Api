package com.tjxt.tjauth.Security;

import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DefaultAuthenticationEventPublisher;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 用真实的 ProviderManager + DaoAuthenticationProvider 验证登录校验与认证事件，
 * 覆盖历史裸 bcrypt、新 {@code {bcrypt}} 哈希、错误密码、禁用账号与用户名不存在。
 */
class SpringSecurityAuthenticationTest {

    private static final String RAW_PASSWORD = "Temp#123456";

    private final String bareHash = new BCryptPasswordEncoder().encode(RAW_PASSWORD);
    private final PasswordEncoder encoder = new LegacyPasswordEncoder();
    private final String taggedHash = encoder.encode(RAW_PASSWORD);
    private final List<Object> publishedEvents = new ArrayList<>();

    private AuthenticationManager authenticationManager;

    @BeforeEach
    void setUp() {
        Map<String, UserDetails> accounts = Map.of(
                "legacy", LoginUserDetails.withPasswordHash("legacy", loginUser(11L), bareHash),
                "tagged", LoginUserDetails.withPasswordHash("tagged", loginUser(12L), taggedHash),
                "remote", LoginUserDetails.remoteVerified("remote", loginUser(13L)),
                "disabled", User.withUsername("disabled").password(taggedHash).disabled(true)
                        .authorities("ROLE_STUDENT").build());

        UserDetailsServiceStub userDetailsService = new UserDetailsServiceStub(accounts);
        DaoAuthenticationProvider provider = new TjDaoAuthenticationProvider(userDetailsService, encoder);
        provider.afterPropertiesSet();
        ProviderManager providerManager = new ProviderManager(provider);
        providerManager.setAuthenticationEventPublisher(
                new DefaultAuthenticationEventPublisher(event -> publishedEvents.add(event)));
        providerManager.afterPropertiesSet();
        authenticationManager = providerManager;
    }

    @Test
    void authenticatesLegacyBareBcryptHash() {
        Authentication result = authenticationManager.authenticate(token("legacy", RAW_PASSWORD));

        LoginUserDetails details = assertInstanceOf(LoginUserDetails.class, result.getPrincipal());
        assertEquals(11L, details.getLoginUser().getUserId().longValue());
        assertTrue(result.isAuthenticated());
        assertTrue(hasSuccessEvent());
    }

    @Test
    void authenticatesPrefixedBcryptHash() {
        Authentication result = authenticationManager.authenticate(token("tagged", RAW_PASSWORD));

        assertInstanceOf(LoginUserDetails.class, result.getPrincipal());
        assertTrue(hasSuccessEvent());
    }

    @Test
    void authenticatesRemoteVerifiedUserWithoutLocalHash() {
        Authentication result = authenticationManager.authenticate(token("remote", "anything"));

        LoginUserDetails details = assertInstanceOf(LoginUserDetails.class, result.getPrincipal());
        assertEquals(13L, details.getLoginUser().getUserId().longValue());
        assertTrue(hasSuccessEvent());
    }

    @Test
    void rejectsWrongPasswordAndPublishesFailureEvent() {
        BadCredentialsException exception = assertThrows(BadCredentialsException.class,
                () -> authenticationManager.authenticate(token("tagged", "wrong-password")));

        AbstractAuthenticationFailureEvent failure = firstFailureEvent();
        assertSame(exception, failure.getException());
    }

    @Test
    void hidesUnknownAccountAsBadCredentials() {
        assertThrows(BadCredentialsException.class,
                () -> authenticationManager.authenticate(token("nobody", RAW_PASSWORD)));
        assertTrue(publishedEvents.stream().anyMatch(AbstractAuthenticationFailureEvent.class::isInstance));
    }

    @Test
    void rejectsDisabledAccount() {
        assertThrows(DisabledException.class,
                () -> authenticationManager.authenticate(token("disabled", RAW_PASSWORD)));
        assertTrue(publishedEvents.stream().anyMatch(AbstractAuthenticationFailureEvent.class::isInstance));
    }

    private boolean hasSuccessEvent() {
        return publishedEvents.stream().anyMatch(AuthenticationSuccessEvent.class::isInstance);
    }

    private AbstractAuthenticationFailureEvent firstFailureEvent() {
        return publishedEvents.stream()
                .filter(AbstractAuthenticationFailureEvent.class::isInstance)
                .map(AbstractAuthenticationFailureEvent.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("未发布认证失败事件"));
    }

    private UsernamePasswordAuthenticationToken token(String username, String password) {
        return UsernamePasswordAuthenticationToken.unauthenticated(username, password);
    }

    private LoginUserDTO loginUser(Long userId) {
        LoginUserDTO user = new LoginUserDTO();
        user.setUserId(userId);
        user.setType(2);
        user.setRoleId(2L);
        user.setRoleName("student");
        return user;
    }

    /** 按用户名返回预置账号，缺失时抛 UsernameNotFoundException。 */
    private record UserDetailsServiceStub(Map<String, UserDetails> accounts)
            implements org.springframework.security.core.userdetails.UserDetailsService {

        @Override
        public UserDetails loadUserByUsername(String username) {
            UserDetails details = accounts.get(username);
            if (details == null) {
                throw new UsernameNotFoundException("账号不存在");
            }
            return details;
        }
    }
}
