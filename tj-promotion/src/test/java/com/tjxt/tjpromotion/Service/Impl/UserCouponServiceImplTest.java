package com.tjxt.tjpromotion.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Exceptions.UnauthorizedException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjpromotion.Constants.PromotionConstants;
import com.tjxt.tjpromotion.Entity.Coupon;
import com.tjxt.tjpromotion.Entity.ExchangeCode;
import com.tjxt.tjpromotion.Entity.UserCoupon;
import com.tjxt.tjpromotion.Enums.ObtainType;
import com.tjxt.tjpromotion.Enums.UserCouponStatus;
import com.tjxt.tjpromotion.Mapper.CouponMapper;
import com.tjxt.tjpromotion.Mapper.ExchangeCodeMapper;
import com.tjxt.tjpromotion.Mapper.UserCouponMapper;
import com.tjxt.tjpromotion.Model.Dto.UserCouponDTO;
import com.tjxt.tjpromotion.Service.IExchangeCodeService;
import com.tjxt.tjpromotion.Utils.CodeUtil;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 领券链路接入事务性 outbox 的单测。
 *
 * <p>覆盖两层：</p>
 * <ol>
 *   <li><b>入口</b>（{@code receiveCoupon/exchangeCoupon}）：Lua 校验通过后只写 outbox 事件
 *       {@code coupon.receive}（payload 是消费端 {@code Consumer<UserCouponDTO>} 直接反序列化的 DTO JSON），
 *       Lua 拒绝/未登录/兑换码非法时一条都不写；</li>
 *   <li><b>落库</b>（{@code checkAndCreateUserCoupon/writeOffCoupon}）：不再追加无消费者、无路由的
 *       {@code promotion.coupon.issued}/{@code promotion.coupon.used} 事件——那种事件只会在 relay 里退避到死信。</li>
 * </ol>
 *
 * <p>不连数据库、不连 MQ、不起 Spring 上下文；另有一条结构守卫测试，确保服务重新拿不到
 * {@code StreamMqHelper}（否则又可能出现绕过 outbox 的直发）。</p>
 */
@ExtendWith(MockitoExtension.class)
class UserCouponServiceImplTest {

    private static final Long USER_ID = 1001L;
    private static final Long COUPON_ID = 2002L;
    private static final Long USER_COUPON_ID = 9001L;
    private static final Integer SERIAL_NUM = 123456;

    /** 领券/兑换事件的 aggregateId：用户券在消费端才 INSERT，写事件时用「用户:券模板」代替 */
    private static final String AGGREGATE_ID = USER_ID + ":" + COUPON_ID;

    @Mock
    private CouponMapper couponMapper;

    @Mock
    private IExchangeCodeService codeService;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private OutboxWriter outboxWriter;

    /** ServiceImpl 的 baseMapper（save/查询都走它），用反射塞进去，避免起 Spring 上下文 */
    @Mock
    private UserCouponMapper userCouponMapper;

    private UserCouponServiceImpl service;

    @BeforeAll
    static void initMyBatisPlusTableInfo() {
        // 单测没有 MyBatis 容器：链式 wrapper 解析列名依赖 TableInfo 缓存，这里手动初始化一次
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), ExchangeCode.class);
    }

    @BeforeEach
    void setUp() {
        // 用 spy 压住 listByIds：核销的查询来自 DB，这里换成内存数据；其余方法走真实实现
        service = spy(new UserCouponServiceImpl(couponMapper, codeService, redisTemplate, outboxWriter));
        ReflectionTestUtils.setField(service, "baseMapper", userCouponMapper);
    }

    @AfterEach
    void tearDown() {
        UserContext.removeUser();
    }

    /* ==================== 入口：成功路径只写 coupon.receive ==================== */

    @Test
    @DisplayName("手动领取：Lua 通过后 append coupon.receive（payload=UserCouponDTO JSON、无信封、无 serialNum 键）")
    void receiveCoupon_shouldAppendCouponReceiveEvent() {
        UserContext.setUser(USER_ID);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(0L);

        service.receiveCoupon(COUPON_ID);

        JSONObject payload = captureSingleReceivePayload();
        // payload 就是消费端 Consumer<UserCouponDTO> 反序列化的那层对象：不能包信封，也不能混入别的字段
        assertEquals(Set.of("userId", "couponId"), payload.keySet());
        assertEquals(USER_ID, payload.getLong("userId"));
        assertEquals(COUPON_ID, payload.getLong("couponId"));
        // 消费端按 UserCouponDTO 解析：字段名与类型必须对得上（DTO 里 serialNum 是 Integer）
        UserCouponDTO dto = JSON.parseObject(payload.toJSONString(), UserCouponDTO.class);
        assertEquals(USER_ID, dto.getUserId());
        assertEquals(COUPON_ID, dto.getCouponId());
        assertNull(dto.getSerialNum());
        // 事件类型必须与路由 key 后半段一致，否则 relay 找不到绑定
        assertEquals("coupon.receive", PromotionConstants.OUTBOX_EVENT_COUPON_RECEIVE);
    }

    @Test
    @DisplayName("兑换码兑换：Lua 反查出券id后 append coupon.receive，payload 带 serialNum")
    void exchangeCoupon_shouldAppendCouponReceiveEventWithSerialNum() {
        UserContext.setUser(USER_ID);
        when(redisTemplate.execute(any(RedisScript.class), anyList(),
                anyString(), anyString(), anyString())).thenReturn(String.valueOf(COUPON_ID));
        String code = CodeUtil.generateCode(SERIAL_NUM, COUPON_ID);

        service.exchangeCoupon(code);

        JSONObject payload = captureSingleReceivePayload();
        assertEquals(Set.of("userId", "couponId", "serialNum"), payload.keySet());
        assertEquals(USER_ID, payload.getLong("userId"));
        assertEquals(COUPON_ID, payload.getLong("couponId"));
        assertEquals(SERIAL_NUM, payload.getInteger("serialNum"));
        UserCouponDTO dto = JSON.parseObject(payload.toJSONString(), UserCouponDTO.class);
        assertEquals(SERIAL_NUM, dto.getSerialNum());
    }

    /* ==================== 入口：失败路径一条事件都不写 ==================== */

    @Test
    @DisplayName("手动领取：Lua 拒绝（库存不足）时不写 outbox")
    void receiveCoupon_whenLuaRejects_shouldNotAppendEvent() {
        UserContext.setUser(USER_ID);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(2L);

        assertThrows(BizIllegalException.class, () -> service.receiveCoupon(COUPON_ID));

        verifyNoInteractions(outboxWriter);
    }

    @Test
    @DisplayName("手动领取：未登录时连 Lua 都不跑，更不写 outbox")
    void receiveCoupon_withoutLogin_shouldNotReachOutbox() {
        assertThrows(UnauthorizedException.class, () -> service.receiveCoupon(COUPON_ID));

        verifyNoInteractions(redisTemplate, outboxWriter);
    }

    @Test
    @DisplayName("兑换码兑换：非法兑换码（格式/校验码校验失败）时不写 outbox")
    void exchangeCoupon_withInvalidCode_shouldNotAppendEvent() {
        UserContext.setUser(USER_ID);

        assertThrows(BadRequestException.class, () -> service.exchangeCoupon("INVALID-CODE"));

        verifyNoInteractions(redisTemplate, outboxWriter);
    }

    @Test
    @DisplayName("兑换码兑换：Lua 拒绝（券已兑完）时不写 outbox")
    void exchangeCoupon_whenLuaRejects_shouldNotAppendEvent() {
        UserContext.setUser(USER_ID);
        when(redisTemplate.execute(any(RedisScript.class), anyList(),
                anyString(), anyString(), anyString())).thenReturn("2");
        String code = CodeUtil.generateCode(SERIAL_NUM, COUPON_ID);

        assertThrows(BizIllegalException.class, () -> service.exchangeCoupon(code));

        verifyNoInteractions(outboxWriter);
    }

    /* ==================== 落库：事件已下线，不再 append ==================== */

    @Test
    @DisplayName("落库（手动领取）：只写 user_coupon，不再 append 无路由的 promotion.coupon.issued")
    void checkAndCreateUserCoupon_receive_shouldNotAppendAnyEvent() {
        Coupon coupon = coupon(ObtainType.PUBLIC);
        when(couponMapper.selectById(COUPON_ID)).thenReturn(coupon);
        when(couponMapper.incrIssueNum(COUPON_ID)).thenReturn(1);
        when(userCouponMapper.insert(any(UserCoupon.class))).thenAnswer(invocation -> {
            invocation.<UserCoupon>getArgument(0).setId(USER_COUPON_ID);
            return 1;
        });

        UserCouponDTO uc = new UserCouponDTO();
        uc.setUserId(USER_ID);
        uc.setCouponId(COUPON_ID);
        service.checkAndCreateUserCoupon(uc);

        verify(userCouponMapper).insert(any(UserCoupon.class));
        // 该事件既没有消费者也没有 tj.outbox.routes 路由：写出去只会在 relay 里重试到死信
        verifyNoInteractions(outboxWriter);
        verifyNoInteractions(codeService);
    }

    @Test
    @DisplayName("落库（兑换码）：回写兑换码状态 + 写 user_coupon，不再 append 事件")
    void checkAndCreateUserCoupon_exchange_shouldNotAppendAnyEvent() {
        Coupon coupon = coupon(ObtainType.ISSUE);
        when(couponMapper.selectById(COUPON_ID)).thenReturn(coupon);
        when(couponMapper.incrIssueNum(COUPON_ID)).thenReturn(1);
        when(userCouponMapper.insert(any(UserCoupon.class))).thenAnswer(invocation -> {
            invocation.<UserCoupon>getArgument(0).setId(USER_COUPON_ID);
            return 1;
        });
        // 兑换码回写用的是链式 wrapper，这里给真实 wrapper 配一个 mock mapper（不会真的连库）
        ExchangeCodeMapper exchangeCodeMapper = mock(ExchangeCodeMapper.class);
        LambdaUpdateChainWrapper<ExchangeCode> chain = new LambdaUpdateChainWrapper<>(exchangeCodeMapper);
        when(codeService.lambdaUpdate()).thenReturn(chain);

        UserCouponDTO uc = new UserCouponDTO();
        uc.setUserId(USER_ID);
        uc.setCouponId(COUPON_ID);
        uc.setSerialNum(SERIAL_NUM);
        service.checkAndCreateUserCoupon(uc);

        verify(exchangeCodeMapper).update(any(), any());
        verifyNoInteractions(outboxWriter);
    }

    @Test
    @DisplayName("落库（重复投递）：INSERT 命中 uk_user_coupon_user_coupon 时按已发放处理，不再自增发放数量")
    void checkAndCreateUserCoupon_whenInsertHitsUniqueKey_shouldNotIncrementIssueNum() {
        Coupon coupon = coupon(ObtainType.PUBLIC);
        when(couponMapper.selectById(COUPON_ID)).thenReturn(coupon);
        when(userCouponMapper.insert(any(UserCoupon.class)))
                .thenThrow(new DuplicateKeyException("uk_user_coupon_user_coupon"));

        UserCouponDTO uc = new UserCouponDTO();
        uc.setUserId(USER_ID);
        uc.setCouponId(COUPON_ID);

        // 重复投递不能把异常抛给 MQ（会触发无意义的重试/死信），也不能再扣一次发放数量
        assertDoesNotThrow(() -> service.checkAndCreateUserCoupon(uc));

        verify(couponMapper, never()).incrIssueNum(anyLong());
        verifyNoInteractions(outboxWriter);
        verifyNoInteractions(codeService);
    }

    @Test
    @DisplayName("核销：DB 更新与模板计数都做了，但不再 append 无路由的 promotion.coupon.used")
    void writeOffCoupon_shouldNotAppendAnyEvent() {
        UserContext.setUser(USER_ID);
        LocalDateTime now = LocalDateTime.now();
        UserCoupon first = userCoupon(USER_COUPON_ID, now);
        UserCoupon second = userCoupon(9002L, now);
        doReturn(List.of(first, second)).when(service).listByIds(anyList());
        when(userCouponMapper.markUsedIfValid(anyLong(), eq(USER_ID), any(LocalDateTime.class),
                anyInt(), anyInt(), any(LocalDateTime.class))).thenReturn(1);
        when(couponMapper.incrUsedNum(eq(COUPON_ID), anyInt())).thenReturn(1);

        service.writeOffCoupon(List.of(USER_COUPON_ID, 9002L));

        verify(userCouponMapper, times(2)).markUsedIfValid(anyLong(), eq(USER_ID),
                any(LocalDateTime.class), anyInt(), anyInt(), any(LocalDateTime.class));
        verify(couponMapper).incrUsedNum(COUPON_ID, 2);
        verifyNoInteractions(outboxWriter);
    }

    /* ==================== 结构守卫 ==================== */

    @Test
    @DisplayName("结构守卫：服务字段与构造器参数里都没有 StreamMqHelper，结构上无法绕过 outbox 直发")
    void shouldNotDependOnStreamMqHelper() {
        assertFalse(Arrays.stream(UserCouponServiceImpl.class.getDeclaredFields())
                        .anyMatch(f -> f.getType() == StreamMqHelper.class || "mqHelper".equals(f.getName())),
                "UserCouponServiceImpl 不应再持有 StreamMqHelper 字段：拿得到它就会有人直发、绕过 outbox");
        List<Class<?>> constructorParams = Arrays.stream(UserCouponServiceImpl.class.getDeclaredConstructors())
                .flatMap(c -> Arrays.stream(c.getParameterTypes()))
                .toList();
        assertFalse(constructorParams.contains(StreamMqHelper.class),
                "构造器不应再注入 StreamMqHelper（实际参数类型：" + constructorParams + "）");
    }

    /* ==================== 工具方法 ==================== */

    /** 断言只 append 了一条 coupon.receive 契约的事件，返回 payload JSON */
    private JSONObject captureSingleReceivePayload() {
        ArgumentCaptor<String> aggregateType = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> aggregateId = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> eventType = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(aggregateType.capture(), aggregateId.capture(),
                eventType.capture(), payload.capture());
        assertEquals(PromotionConstants.OUTBOX_AGGREGATE_COUPON, aggregateType.getValue());
        assertEquals(AGGREGATE_ID, aggregateId.getValue());
        assertEquals("coupon.receive", eventType.getValue());
        return JSON.parseObject(payload.getValue());
    }

    private Coupon coupon(ObtainType obtainWay) {
        return new Coupon()
                .setId(COUPON_ID)
                .setName("满100减10")
                .setType(1)
                .setObtainWay(obtainWay)
                .setTotalNum(100)
                .setTermDays(30);
    }

    private UserCoupon userCoupon(Long id, LocalDateTime now) {
        return new UserCoupon()
                .setId(id)
                .setUserId(USER_ID)
                .setCouponId(COUPON_ID)
                .setTermBeginTime(now.minusDays(1))
                .setTermEndTime(now.plusDays(1))
                .setStatus(UserCouponStatus.UNUSED);
    }
}
