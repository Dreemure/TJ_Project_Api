package com.tjxt.tjpromotion.Service.Impl;

import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Cache.CategoryCache;
import com.tjxt.tjpromotion.Constants.PromotionConstants;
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
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 发券活动开始（beginIssue）的单测。
 *
 * <p>2026-12-13 起活动维度的 {@code promotion.coupon.issued} 事件下线（没有消费者、没有
 * {@code tj.outbox.routes} 路由，写出去只会在 relay 里退避到死信），所以这里不再断言任何 outbox append，
 * 改为断言真正生效的副作用：券状态落库、发放缓存、兑换码生成、发券列表缓存失效。</p>
 *
 * <p>另有结构守卫测试，确保本类重新拿不到 {@link OutboxWriter}/{@link StreamMqHelper}。</p>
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
    private CouponMapper couponMapper;

    private CouponServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new CouponServiceImpl(scopeService, codeService, userCouponService, categoryCache,
                redisTemplate, cacheHelper);
        ReflectionTestUtils.setField(service, "baseMapper", couponMapper);
    }

    @AfterEach
    void tearDown() {
        UserContext.removeUser();
    }

    @Test
    @DisplayName("立即发放：状态置 ISSUING、写领券缓存、清发券列表缓存，且不生成兑换码")
    void beginIssue_immediately_shouldUpdateCacheWithoutAppendingEvent() {
        Coupon coupon = coupon(CouponStatus.DRAFT, ObtainType.PUBLIC);
        when(couponMapper.selectById(COUPON_ID)).thenReturn(coupon);
        HashOperations<String, Object, Object> hashOps = mockHashOperations();

        CouponIssueFormDTO dto = new CouponIssueFormDTO();
        dto.setId(COUPON_ID);
        dto.setIssueBeginTime(null);   // null = 立刻发放
        dto.setIssueEndTime(LocalDateTime.now().plusDays(7));
        service.beginIssue(dto);

        Coupon updated = captureUpdatedCoupon();
        assertEquals(CouponStatus.ISSUING, updated.getStatus());
        assertNotNull(updated.getIssueBeginTime(), "立刻发放必须把开始时间落成当前时间");
        // 领券 Lua 脚本读的缓存必须先写好，否则立刻发放的券领不到
        verify(hashOps).putAll(eq(PromotionConstants.COUPON_CACHE_KEY_PREFIX + COUPON_ID), anyMap());
        verify(cacheHelper).evictAfterCommit(PromotionConstants.ISSUING_COUPON_LIST_KEY);
        // 手动领取的券不需要兑换码
        verifyNoInteractions(codeService);
    }

    @Test
    @DisplayName("预约发放：状态置 UN_ISSUE，不写领券缓存、不生成兑换码")
    void beginIssue_scheduled_shouldOnlyUpdateStatus() {
        Coupon coupon = coupon(CouponStatus.PAUSE, ObtainType.PUBLIC);
        when(couponMapper.selectById(COUPON_ID)).thenReturn(coupon);

        CouponIssueFormDTO dto = new CouponIssueFormDTO();
        dto.setId(COUPON_ID);
        dto.setIssueBeginTime(LocalDateTime.now().plusDays(1));
        dto.setIssueEndTime(LocalDateTime.now().plusDays(8));
        service.beginIssue(dto);

        Coupon updated = captureUpdatedCoupon();
        assertEquals(CouponStatus.UN_ISSUE, updated.getStatus());
        // 没到发放时间：不写缓存（Lua 会拿不到 key，也就不会提前放券）
        verifyNoInteractions(redisTemplate, codeService);
        verify(cacheHelper).evictAfterCommit(PromotionConstants.ISSUING_COUPON_LIST_KEY);
    }

    @Test
    @DisplayName("指定发放 + 待发放：立刻发放时顺带异步生成兑换码")
    void beginIssue_issueCoupon_shouldGenerateExchangeCodes() {
        Coupon coupon = coupon(CouponStatus.DRAFT, ObtainType.ISSUE);
        when(couponMapper.selectById(COUPON_ID)).thenReturn(coupon);
        mockHashOperations();

        CouponIssueFormDTO dto = new CouponIssueFormDTO();
        dto.setId(COUPON_ID);
        dto.setIssueBeginTime(null);
        dto.setIssueEndTime(LocalDateTime.now().plusDays(7));
        service.beginIssue(dto);

        assertEquals(CouponStatus.ISSUING, captureUpdatedCoupon().getStatus());
        verify(codeService).asyncGenerateCode(any(Coupon.class));
    }

    @Test
    @DisplayName("结构守卫：构造器与字段里都没有 OutboxWriter/StreamMqHelper，本类无法 append 或直发")
    void shouldNotDependOnOutboxWriterOrMqHelper() {
        assertFalse(Arrays.stream(CouponServiceImpl.class.getDeclaredFields())
                        .anyMatch(f -> f.getType() == OutboxWriter.class || f.getType() == StreamMqHelper.class),
                "CouponServiceImpl 不应再持有 OutboxWriter：活动维度事件已下线");
        List<Class<?>> constructorParams = Arrays.stream(CouponServiceImpl.class.getDeclaredConstructors())
                .flatMap(c -> Arrays.stream(c.getParameterTypes()))
                .toList();
        assertFalse(constructorParams.contains(OutboxWriter.class)
                        || constructorParams.contains(StreamMqHelper.class),
                "构造器不应再注入 OutboxWriter/StreamMqHelper（实际参数类型：" + constructorParams + "）");
    }

    /* ==================== 工具方法 ==================== */

    @SuppressWarnings("unchecked")
    private HashOperations<String, Object, Object> mockHashOperations() {
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        return hashOps;
    }

    private Coupon captureUpdatedCoupon() {
        ArgumentCaptor<Coupon> captor = ArgumentCaptor.forClass(Coupon.class);
        verify(couponMapper).updateById(captor.capture());
        return captor.getValue();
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
