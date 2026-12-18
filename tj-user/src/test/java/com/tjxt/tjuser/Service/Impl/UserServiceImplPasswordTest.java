package com.tjxt.tjuser.Service.Impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Constants.AuthConstants;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.AuthGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.tjxt.tjuser.Config.UserConfig;
import com.tjxt.tjuser.Constants.UserConstants;
import com.tjxt.tjuser.Entity.User;
import com.tjxt.tjuser.Mapper.UserMapper;
import com.tjxt.tjuser.Model.Dto.UserFormDTO;
import com.tjxt.tjuser.Service.ICodeService;
import com.tjxt.tjuser.Service.IUserDetailService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 校验 tj-user 各密码写路径的存储格式，以及历史裸 BCrypt 数据在改密时的可读性。
 */
class UserServiceImplPasswordTest {

    /**
     * MyBatis-Plus 的 lambda 列缓存由 {@code TableInfoHelper.initTableInfo} 初始化；单跑本测试类时
     * 没有 MyBatis 上下文，需显式初始化 User 的元数据，不能依赖别的测试类先跑（CI 的测试类
     * 执行顺序与本地不同，曾出现 can not find lambda cache for this entity [User]）。
     */
    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);
    }

    private UserMapper userMapper;
    private RedisCacheHelper cacheHelper;
    private SensitiveFieldCrypto fieldCrypto;
    private ICodeService codeService;
    private AuthGrpcClient authClient;
    private IUserDetailService detailService;
    private StringRedisTemplate stringRedisTemplate;
    private ValueOperations<String, String> valueOperations;
    private PasswordEncoder passwordEncoder;
    private UserServiceImpl userService;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        cacheHelper = mock(RedisCacheHelper.class);
        fieldCrypto = mock(SensitiveFieldCrypto.class);
        codeService = mock(ICodeService.class);
        authClient = mock(AuthGrpcClient.class);
        detailService = mock(IUserDetailService.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        // 使用与生产 Bean 完全相同的编码器配置
        passwordEncoder = new UserConfig().passwordEncoder();
        userService = new UserServiceImpl(cacheHelper, fieldCrypto, passwordEncoder,
                codeService, authClient, detailService, stringRedisTemplate);
        ReflectionTestUtils.setField(userService, "baseMapper", userMapper);
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @AfterEach
    void tearDown() {
        UserContext.removeUser();
    }

    @Test
    void resetPasswordWritesBcryptHashOfDefaultPassword() {
        when(userMapper.updateById(any(User.class))).thenReturn(1);

        userService.resetPassword(7L);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(captor.capture());
        User updated = captor.getValue();

        assertThat(updated.getId()).isEqualTo(7L);
        assertThat(updated.getPassword()).startsWith("{bcrypt}$2a$")
                .isNotEqualTo(UserConstants.DEFAULT_PASSWORD);
        assertThat(passwordEncoder.matches(UserConstants.DEFAULT_PASSWORD, updated.getPassword())).isTrue();
        assertThat(passwordEncoder.matches("not-the-default", updated.getPassword())).isFalse();
        // 重置后仍需吊销该账号已签发的会话
        verify(valueOperations).set(startsWith(AuthConstants.ACCOUNT_SESSIONS_REVOKED_AT), anyString());
    }

    @Test
    void saveUserStoresBcryptHashOfDefaultPassword() {
        UserDTO dto = new UserDTO();
        dto.setCellPhone("13800000000");
        dto.setType(1);
        dto.setRoleId(10L);
        when(fieldCrypto.blindIndex("13800000000")).thenReturn("a".repeat(64));
        when(detailService.save(any())).thenReturn(true);
        // 真实插入由 MyBatis-Plus 雪花策略回填主键，注册事件与详情都要用它，这里模拟同样的效果
        when(userMapper.insert(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(1001L);
            return 1;
        });

        userService.saveUser(dto);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        User inserted = captor.getValue();

        assertThat(inserted.getPassword()).startsWith("{bcrypt}$2a$");
        assertThat(passwordEncoder.matches(UserConstants.DEFAULT_PASSWORD, inserted.getPassword())).isTrue();
        assertThat(inserted.getCellPhoneHash()).isEqualTo("a".repeat(64));
    }

    @Test
    void changePasswordAcceptsLegacyRawBcryptAndWritesPrefixedHash() {
        String legacyHash = new BCryptPasswordEncoder().encode("old-pass");
        assertThat(legacyHash).doesNotStartWith("{bcrypt}");
        User existing = new User();
        existing.setId(9L);
        existing.setPassword(legacyHash);
        when(userMapper.selectById(9L)).thenReturn(existing);
        when(userMapper.updateById(any(User.class))).thenReturn(1);
        UserContext.setUser(9L);

        UserFormDTO form = new UserFormDTO();
        form.setOldPassword("old-pass");
        form.setPassword("new-pass");

        userService.updateUserWithPassword(form);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(captor.capture());
        User updated = captor.getValue();

        assertThat(updated.getId()).isEqualTo(9L);
        assertThat(updated.getPassword()).startsWith("{bcrypt}$2a$");
        assertThat(passwordEncoder.matches("new-pass", updated.getPassword())).isTrue();
        assertThat(passwordEncoder.matches("old-pass", updated.getPassword())).isFalse();
    }
}
