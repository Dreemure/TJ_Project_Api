package com.tjxt.tjpromotion.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Cache.CategoryCache;
import com.tjxt.tjpromotion.Entity.Coupon;
import com.tjxt.tjpromotion.Enums.CouponStatus;
import com.tjxt.tjpromotion.Enums.ObtainType;
import com.tjxt.tjpromotion.Mapper.CouponMapper;
import com.tjxt.tjpromotion.Model.Dto.CouponIssueFormDTO;
import com.tjxt.tjpromotion.Service.ICouponScopeService;
import com.tjxt.tjpromotion.Service.IExchangeCodeService;
import com.tjxt.tjpromotion.Service.IUserCouponService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 发券活动开始（beginIssue）接入 outbox 的单测：mock 掉 DB / Redis / 兑换码服务，
 * 只验证成功路径上 append 的事件类型与 payload。
 */
@ExtendWith(MockitoExtension.class)
class CouponServiceImplTest {

    private static final Long COUPON_ID = 10L;

    @Mock
    private ICouponScopeService scopeService;

    @Mock
    private IExchangeCodeService codeService;

    @Mock
    private IUserCouponService userCouponService;

    @Mock
    private CategoryCache categoryCache;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private RedisCacheHelper cacheHelper;

    @Mock
    private OutboxWriter outboxWriter;

    @Mock
    private CouponMapper couponMapper;

    private CouponServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new CouponServiceImpl(scopeService, codeService, userCouponService, categoryCache,
                redisTemplate, cacheHelper, outboxWriter);
        ReflectionTestUtils.setField(service, "baseMapper", couponMapper);
    }

    @AfterEach
    void tearDown() {
        UserContext.removeUser();
    }

    @Test
    @DisplayName("立即发放：DB 更新后 append 活动维度 promotion.coupon.issued（aggregateId=券模板id）")
    void beginIssue_immediately_shouldAppendIssuedEvent() {
        Coupon coupon = coupon(CouponStatus.DRAFT, ObtainType.PUBLIC);
        when(couponMapper.selectById(COUPON_ID)).thenReturn(coupon);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);

        CouponIssueFormDTO dto = new CouponIssueFormDTO();
        dto.setId(COUPON_ID);
        dto.setIssueBeginTime(null);   // null = 立刻发放
        dto.setIssueEndTime(LocalDateTime.now().plusDays(7));
        service.beginIssue(dto);

        JSONObject payload = captureSingleIssuedPayload();
        assertEquals(COUPON_ID, payload.getLong("couponId"));
        assertEquals("activity", payload.getString("scope"));
        assertEquals(Boolean.TRUE, payload.getBoolean("isBegin"));
        assertEquals(CouponStatus.ISSUING.getValue(), payload.getIntValue("status"));
        assertEquals(ObtainType.PUBLIC.getValue(), payload.getIntValue("obtainWay"));
        assertEquals(100, payload.getIntValue("totalNum"));
        assertNotNull(payload.get("issueBeginTime"));
        assertNotNull(payload.get("issueEndTime"));
        // 用户券维度字段不适用于活动发放事件
        assertFalse(payload.containsKey("userCouponId"));
        // 手动领取的券不生成兑换码
        verifyNoInteractions(codeService);
    }

    @Test
    @DisplayName("预约发放：isBegin=false，事件仍为 issued（payload 标记未开始）")
    void beginIssue_scheduled_shouldAppendIssuedEvent() {
        Coupon coupon = coupon(CouponStatus.PAUSE, ObtainType.PUBLIC);
        when(couponMapper.selectById(COUPON_ID)).thenReturn(coupon);

        CouponIssueFormDTO dto = new CouponIssueFormDTO();
        dto.setId(COUPON_ID);
        dto.setIssueBeginTime(LocalDateTime.now().plusDays(1));
        dto.setIssueEndTime(LocalDateTime.now().plusDays(8));
        service.beginIssue(dto);

        JSONObject payload = captureSingleIssuedPayload();
        assertEquals(Boolean.FALSE, payload.getBoolean("isBegin"));
        assertEquals(CouponStatus.UN_ISSUE.getValue(), payload.getIntValue("status"));
        verifyNoInteractions(codeService);
    }

    private JSONObject captureSingleIssuedPayload() {
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(eq("coupon"), eq(String.valueOf(COUPON_ID)),
                eq("promotion.coupon.issued"), payload.capture());
        return JSON.parseObject(payload.getValue());
    }

    private Coupon coupon(CouponStatus status, ObtainType obtainWay) {
        return new Coupon()
                .setId(COUPON_ID)
                .setName("满100减10")
                .setType(1)
                .setStatus(status)
                .setObtainWay(obtainWay)
                .setTotalNum(100)
                .setTermDays(30);
    }
}
