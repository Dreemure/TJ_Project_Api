package com.tjxt.tjuser.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import com.tjxt.tjmicroservice.Client.AuthGrpcClient;
import com.tjxt.tjmicroservice.Client.TradeGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.tjxt.tjuser.Config.UserConfig;
import com.tjxt.tjuser.Entity.User;
import com.tjxt.tjuser.Entity.UserDetail;
import com.tjxt.tjuser.Mapper.UserMapper;
import com.tjxt.tjuser.Model.Dto.StudentFormDTO;
import com.tjxt.tjuser.Service.ICodeService;
import com.tjxt.tjuser.Service.IUserDetailService;
import com.tjxt.tjuser.Service.IUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 注册成功路径接入 outbox 的单元测试。
 *
 * <p>OutboxWriter、Mapper、Redis、gRPC 客户端全部 mock，不连 MQ、不连 DB；
 * 只验证"落库成功之后 append 的事件类型 / 聚合 id / payload 非敏感字段"。</p>
 */
class UserRegistrationOutboxTest {

    private static final String PHONE = "13800000000";
    private static final String PHONE_HASH = "a".repeat(64);

    private UserMapper userMapper;
    private RedisCacheHelper cacheHelper;
    private SensitiveFieldCrypto fieldCrypto;
    private ICodeService codeService;
    private AuthGrpcClient authClient;
    private IUserDetailService detailService;
    private StringRedisTemplate stringRedisTemplate;
    private OutboxWriter outboxWriter;
    private PasswordEncoder passwordEncoder;
    private UserServiceImpl userService;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        cacheHelper = mock(RedisCacheHelper.class);
        fieldCrypto = mock(SensitiveFieldCrypto.class);
        codeService = mock(ICodeService.class);
        authClient = mock(AuthGrpcClient.class);
        detailService = mock(IUserDetailService.class);
        stringRedisTemplate = mock(StringRedisTemplate.class);
        outboxWriter = mock(OutboxWriter.class);
        passwordEncoder = new UserConfig().passwordEncoder();
        userService = new UserServiceImpl(cacheHelper, fieldCrypto, passwordEncoder,
                codeService, authClient, detailService, stringRedisTemplate, outboxWriter);
        ReflectionTestUtils.setField(userService, "baseMapper", userMapper);
    }

    @Test
    void studentRegistrationAppendsUserRegisteredEventWithoutSensitiveFields() {
        IUserService iUserService = mock(IUserService.class);
        TradeGrpcClient tradeGrpcClient = mock(TradeGrpcClient.class);
        StudentServiceImpl studentService = new StudentServiceImpl(
                iUserService, detailService, tradeGrpcClient, outboxWriter);

        // 真实流程里主键由 MyBatis-Plus 雪花策略在 insert 时回填，这里用 mock 模拟同样的效果
        doAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(9001L);
            return null;
        }).when(iUserService).addUserByPhone(any(User.class), eq("123456"));
        when(detailService.save(any(UserDetail.class))).thenReturn(true);

        StudentFormDTO form = new StudentFormDTO();
        form.setCellPhone(PHONE);
        form.setPassword("PlainPwd!2026");
        form.setCode("123456");

        studentService.saveStudent(form);

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(eq("user"), eq("9001"), eq("user.registered"), payloadCaptor.capture());
        JSONObject payload = JSON.parseObject(payloadCaptor.getValue());
        assertThat(payload.getLongValue("userId")).isEqualTo(9001L);
        assertThat(payload.getIntValue("userType")).isEqualTo(2);
        assertThat(payload.getString("source")).isEqualTo("student_register");
        assertThat(payload.getString("registeredAt")).isNotBlank();
        assertThat(payloadCaptor.getValue())
                .doesNotContain(PHONE)
                .doesNotContain("PlainPwd!2026");
    }

    @Test
    void adminSaveUserAppendsUserRegisteredEvent() {
        when(fieldCrypto.blindIndex(PHONE)).thenReturn(PHONE_HASH);
        when(userMapper.insert(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(7001L);
            return 1;
        });
        when(detailService.save(any(UserDetail.class))).thenReturn(true);

        UserDTO dto = new UserDTO();
        dto.setCellPhone(PHONE);
        dto.setType(1);
        dto.setRoleId(10L);

        Long userId = userService.saveUser(dto);

        assertThat(userId).isEqualTo(7001L);
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(eq("user"), eq("7001"), eq("user.registered"), payloadCaptor.capture());
        JSONObject payload = JSON.parseObject(payloadCaptor.getValue());
        assertThat(payload.getLongValue("userId")).isEqualTo(7001L);
        assertThat(payload.getIntValue("userType")).isEqualTo(1);
        assertThat(payload.getString("source")).isEqualTo("admin_create");
        assertThat(payload.getString("registeredAt")).isNotBlank();
        assertThat(payloadCaptor.getValue()).doesNotContain(PHONE);
    }
}
