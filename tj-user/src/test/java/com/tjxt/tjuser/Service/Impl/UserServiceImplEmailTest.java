package com.tjxt.tjuser.Service.Impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.AuthGrpcClient;
import com.tjxt.tjuser.Config.UserConfig;
import com.tjxt.tjuser.Constants.UserConstants;
import com.tjxt.tjuser.Constants.UserErrorInfo;
import com.tjxt.tjuser.Entity.User;
import com.tjxt.tjuser.Entity.UserDetail;
import com.tjxt.tjuser.Mapper.UserDetailMapper;
import com.tjxt.tjuser.Mapper.UserMapper;
import com.tjxt.tjuser.Service.ICodeService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 当前登录用户绑定/修改邮箱与解绑邮箱逻辑测试。
 */
class UserServiceImplEmailTest {

    private UserMapper userMapper;
    private UserDetailMapper detailMapper;
    private RedisCacheHelper cacheHelper;
    private PasswordEncoder passwordEncoder;
    private UserServiceImpl userService;

    @BeforeAll
    static void initMybatisMeta() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), UserDetail.class);
    }

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        detailMapper = mock(UserDetailMapper.class);
        cacheHelper = mock(RedisCacheHelper.class);
        passwordEncoder = new UserConfig().passwordEncoder();

        SensitiveFieldCrypto fieldCrypto = mock(SensitiveFieldCrypto.class);
        UserDetailServiceImpl detailService = new UserDetailServiceImpl(fieldCrypto);
        ReflectionTestUtils.setField(detailService, "baseMapper", detailMapper);

        userService = new UserServiceImpl(
                cacheHelper,
                fieldCrypto,
                passwordEncoder,
                mock(ICodeService.class),
                mock(AuthGrpcClient.class),
                detailService,
                mock(StringRedisTemplate.class));
        ReflectionTestUtils.setField(userService, "baseMapper", userMapper);
    }

    @AfterEach
    void tearDown() {
        UserContext.removeUser();
    }

    @Test
    @DisplayName("绑定邮箱：更新 user_detail.email 并清理用户缓存")
    void bindEmailUpdatesDetailAndEvictsCache() {
        UserContext.setUser(12L);
        when(detailMapper.selectById(12L)).thenReturn(new UserDetail().setId(12L).setEmail(null));
        when(detailMapper.updateById(any(UserDetail.class))).thenReturn(1);

        userService.updateCurrentUserEmail("  alice@example.com  ");

        ArgumentCaptor<UserDetail> captor = ArgumentCaptor.forClass(UserDetail.class);
        verify(detailMapper).updateById(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo(12L);
        assertThat(captor.getValue().getEmail()).isEqualTo("alice@example.com");
        verify(cacheHelper).evictAllAfterCommit(List.of(UserConstants.userProfile(12L), UserConstants.myInfo(12L)));
    }

    @Test
    @DisplayName("绑定相同邮箱（忽略大小写）直接拒绝")
    void bindSameEmailIsRejected() {
        UserContext.setUser(12L);
        when(detailMapper.selectById(12L)).thenReturn(new UserDetail().setId(12L).setEmail("Alice@Example.com"));

        assertThatThrownBy(() -> userService.updateCurrentUserEmail("alice@example.com"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage(UserErrorInfo.Msg.EMAIL_SAME_AS_CURRENT);
        verify(detailMapper, never()).updateById(any(UserDetail.class));
    }

    @Test
    @DisplayName("解绑邮箱：校验密码通过后显式置空 email 列并清理缓存")
    @SuppressWarnings("unchecked")
    void unbindEmailClearsColumnToNullAfterPasswordCheck() {
        UserContext.setUser(12L);
        User user = new User().setId(12L).setPassword(passwordEncoder.encode("secret123"));
        when(userMapper.selectById(12L)).thenReturn(user);
        when(detailMapper.selectById(12L)).thenReturn(new UserDetail().setId(12L).setEmail("alice@example.com"));
        when(detailMapper.update(any(UserDetail.class), any(LambdaUpdateWrapper.class))).thenReturn(1);

        userService.unbindCurrentUserEmail("secret123");

        ArgumentCaptor<LambdaUpdateWrapper<UserDetail>> wrapperCaptor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(detailMapper).update(any(UserDetail.class), wrapperCaptor.capture());
        LambdaUpdateWrapper<UserDetail> wrapper = wrapperCaptor.getValue();
        assertThat(wrapper.getSqlSet()).contains("email=");
        assertThat(wrapper.getParamNameValuePairs().values()).contains((Object) null);
        verify(cacheHelper).evictAllAfterCommit(List.of(UserConstants.userProfile(12L), UserConstants.myInfo(12L)));
    }

    @Test
    @DisplayName("解绑邮箱：传入错误密码时拒绝解绑")
    void unbindEmailRejectsWrongPassword() {
        UserContext.setUser(12L);
        User user = new User().setId(12L).setPassword(passwordEncoder.encode("secret123"));
        when(userMapper.selectById(12L)).thenReturn(user);

        assertThatThrownBy(() -> userService.unbindCurrentUserEmail("wrong-pass"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage(UserErrorInfo.Msg.INVALID_UN_OR_PW);
        verify(detailMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("解绑邮箱：未绑定邮箱时幂等返回不报错，不触发无意义更新")
    void unbindEmailIsIdempotentWhenNotBound() {
        UserContext.setUser(12L);
        User user = new User().setId(12L).setPassword(passwordEncoder.encode("secret123"));
        when(userMapper.selectById(12L)).thenReturn(user);
        when(detailMapper.selectById(12L)).thenReturn(new UserDetail().setId(12L).setEmail(null));

        userService.unbindCurrentUserEmail(null);

        verify(detailMapper, never()).update(any(), any());
        verify(cacheHelper).evictAllAfterCommit(List.of(UserConstants.userProfile(12L), UserConstants.myInfo(12L)));
    }

    @Test
    @DisplayName("未登录时调用绑定或解绑邮箱均拒绝")
    void unauthenticatedCallsAreRejected() {
        assertThatThrownBy(() -> userService.updateCurrentUserEmail("a@b.com"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> userService.unbindCurrentUserEmail(null))
                .isInstanceOf(BadRequestException.class);
    }
}
