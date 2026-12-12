package com.tjxt.tjuser.Service.Impl;

import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import com.tjxt.tjuser.Entity.User;
import com.tjxt.tjuser.Mapper.UserMapper;
import com.tjxt.tjuser.Service.ICodeService;
import com.tjxt.tjuser.Service.IUserDetailService;
import com.tjxt.tjmicroservice.Client.AuthGrpcClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 登录成功后的历史 bcrypt 密码升级（rehash）。
 */
class UserServiceImplRehashTest {

    private UserMapper userMapper;
    private PasswordEncoder passwordEncoder;
    private UserServiceImpl service;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        passwordEncoder = mock(PasswordEncoder.class);
        service = new UserServiceImpl(
                mock(RedisCacheHelper.class),
                mock(SensitiveFieldCrypto.class),
                passwordEncoder,
                mock(ICodeService.class),
                mock(AuthGrpcClient.class),
                mock(IUserDetailService.class),
                mock(StringRedisTemplate.class),
                mock(OutboxWriter.class));
        // ServiceImpl 的 baseMapper 由 Spring 注入，这里手动塞 mock
        ReflectionTestUtils.setField(service, "baseMapper", userMapper);
    }

    @Test
    @DisplayName("存量裸 bcrypt：登录成功后升级为带 {bcrypt} 前缀")
    void upgradesLegacyBcrypt() {
        User user = new User();
        user.setId(9L);
        user.setPassword("$2a$10$legacyHash");
        when(passwordEncoder.encode("pass")).thenReturn("{bcrypt}$2a$10$newHash");
        when(userMapper.update(isNull(), any())).thenReturn(1);

        ReflectionTestUtils.invokeMethod(service, "upgradeLegacyPassword", user, "pass");

        verify(passwordEncoder).encode("pass");
        verify(userMapper).update(isNull(), any());
    }

    @Test
    @DisplayName("已是 {bcrypt} 前缀：不再重复编码、不写库")
    void skipsAlreadyPrefixed() {
        User user = new User();
        user.setId(9L);
        user.setPassword("{bcrypt}$2a$10$hash");

        ReflectionTestUtils.invokeMethod(service, "upgradeLegacyPassword", user, "pass");

        verify(passwordEncoder, never()).encode(any());
        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("空密码或空输入：直接跳过")
    void skipsBlank() {
        User user = new User();
        user.setId(9L);
        user.setPassword("");

        ReflectionTestUtils.invokeMethod(service, "upgradeLegacyPassword", user, "pass");
        ReflectionTestUtils.invokeMethod(service, "upgradeLegacyPassword", user, null);

        verifyNoInteractions(passwordEncoder);
        verifyNoInteractions(userMapper);
    }
}
