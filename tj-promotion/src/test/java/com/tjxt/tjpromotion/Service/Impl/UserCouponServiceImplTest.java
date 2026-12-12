package com.tjxt.tjpromotion.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Utils.UserContext;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 发券 / 核销接入 outbox 的单测：只 mock 掉 mapper、Redis、MQ 与 OutboxWriter，
 * 不连数据库、不连 MQ、不起 Spring 上下文。
 */
@ExtendWith(MockitoExtension.class)
class UserCouponServiceImplTest {

    private static final Long USER_ID = 1001L;
    private static final Long COUPON_ID = 2002L;
    private static final Long USER_COUPON_ID = 9001L;
    private static final Integer SERIAL_NUM = 123456;

    @Mock
    private CouponMapper couponMapper;

    @Mock
    private IExchangeCodeService codeService;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private StreamMqHelper mqHelper;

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
        service = spy(new UserCouponServiceImpl(couponMapper, codeService, redisTemplate, mqHelper, outboxWriter));
        ReflectionTestUtils.setField(service, "baseMapper", userCouponMapper);
    }

    @AfterEach
    void tearDown() {
        UserContext.removeUser();
    }

    @Test
    @DisplayName("手动领取落库成功：append promotion.coupon.issued，source=receive")
    void checkAndCreateUserCoupon_receive_shouldAppendIssuedEvent() {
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

        JSONObject payload = captureSingleIssuedPayload();
        assertEquals(USER_ID, payload.getLong("userId"));
        assertEquals(COUPON_ID, payload.getLong("couponId"));
        assertEquals(USER_COUPON_ID, payload.getLong("userCouponId"));
        assertEquals(1, payload.getIntValue("quantity"));
        assertEquals("receive", payload.getString("source"));
        // 手动领取没有兑换码序列号：OutboxPayloads 会跳过 null，字段不应出现
        assertFalse(payload.containsKey("serialNum"));
        assertEquals(ObtainType.PUBLIC.getValue(), payload.getIntValue("obtainWay"));
        // 领取只发 MQ 之外的 outbox，不再额外发消息
        verifyNoInteractions(mqHelper);
        verifyNoInteractions(codeService);
    }

    @Test
    @DisplayName("兑换码兑换落库成功：append promotion.coupon.issued，source=exchange 且带 serialNum")
    void checkAndCreateUserCoupon_exchange_shouldAppendIssuedEvent() {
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

        JSONObject payload = captureSingleIssuedPayload();
        assertEquals(USER_COUPON_ID, payload.getLong("userCouponId"));
        assertEquals("exchange", payload.getString("source"));
        assertEquals(SERIAL_NUM.intValue(), payload.getIntValue("serialNum"));
        assertEquals(ObtainType.ISSUE.getValue(), payload.getIntValue("obtainWay"));
        // 兑换必须回写兑换码状态（链式 update 最终打到 mapper 的 update）
        verify(exchangeCodeMapper).update(any(), any());
        verifyNoInteractions(mqHelper);
    }

    @Test
    @DisplayName("核销成功：每张用户券 append 一条 promotion.coupon.used")
    void writeOffCoupon_shouldAppendUsedEventPerUserCoupon() {
        UserContext.setUser(USER_ID);
        LocalDateTime now = LocalDateTime.now();
        UserCoupon first = userCoupon(USER_COUPON_ID, now);
        UserCoupon second = userCoupon(9002L, now);
        doReturn(List.of(first, second)).when(service).listByIds(anyList());
        when(userCouponMapper.markUsedIfValid(anyLong(), eq(USER_ID), any(LocalDateTime.class),
                anyInt(), anyInt(), any(LocalDateTime.class))).thenReturn(1);
        when(couponMapper.incrUsedNum(eq(COUPON_ID), anyInt())).thenReturn(1);

        service.writeOffCoupon(List.of(USER_COUPON_ID, 9002L));

        ArgumentCaptor<String> aggregateId = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter, times(2)).append(eq("coupon"), aggregateId.capture(),
                eq("promotion.coupon.used"), payload.capture());
        assertEquals(List.of(String.valueOf(USER_COUPON_ID), "9002"), aggregateId.getAllValues());
        JSONObject firstPayload = JSON.parseObject(payload.getAllValues().get(0));
        assertEquals(USER_ID, firstPayload.getLong("userId"));
        assertEquals(COUPON_ID, firstPayload.getLong("couponId"));
        assertEquals(USER_COUPON_ID, firstPayload.getLong("userCouponId"));
        assertEquals(1, firstPayload.getIntValue("quantity"));
        assertNotNull(firstPayload.get("usedTime"));
        verifyNoInteractions(mqHelper);
    }

    private JSONObject captureSingleIssuedPayload() {
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(eq("coupon"), eq(String.valueOf(USER_COUPON_ID)),
                eq("promotion.coupon.issued"), payload.capture());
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
