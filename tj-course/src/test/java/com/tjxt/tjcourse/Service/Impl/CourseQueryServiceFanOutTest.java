package com.tjxt.tjcourse.Service.Impl;

import com.alibaba.fastjson2.TypeReference;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjcourse.Constants.CourseStatus;
import com.tjxt.tjcourse.Mapper.CourseQueryMapper;
import com.tjxt.tjcourse.Model.Dto.CoursePageQuery;
import com.tjxt.tjcourse.Model.Query.CoursePageRow;
import com.tjxt.tjcourse.Model.Vo.CoursePageVO;
import com.tjxt.tjcourse.Service.CourseDraftQueryService;
import com.tjxt.tjmicroservice.Client.TradeGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CourseQueryServiceFanOutTest {

    @AfterEach
    void cleanContext() {
        UserContext.removeUser();
        MDC.clear();
    }

    @Test
    @DisplayName("课程分页查询：并行扇出更新人姓名与报名人数，透传上下文并组装 VO")
    @SuppressWarnings("unchecked")
    void queryPageFansOutUpdaterNamesAndEnrollCountsConcurrently() {
        CourseQueryMapper queryMapper = mock(CourseQueryMapper.class);
        UserGrpcClient userClient = mock(UserGrpcClient.class);
        TradeGrpcClient tradeClient = mock(TradeGrpcClient.class);
        CourseDraftQueryService draftQueryService = mock(CourseDraftQueryService.class);
        RedisCacheHelper cacheHelper = mock(RedisCacheHelper.class);

        CoursePageRow row1 = new CoursePageRow();
        row1.setId(101L);
        row1.setName("Spring Boot 实战");
        row1.setUpdater(10L);
        row1.setStatus(CourseStatus.SHELF.getStatus());

        CoursePageRow row2 = new CoursePageRow();
        row2.setId(102L);
        row2.setName("分布式系统设计");
        row2.setUpdater(20L);
        row2.setStatus(CourseStatus.SHELF.getStatus());

        Page<CoursePageRow> mpPage = new Page<>(1, 10, 2);
        mpPage.setRecords(List.of(row1, row2));
        when(queryMapper.selectPublishedPage(any(Page.class), any(CoursePageQuery.class))).thenReturn(mpPage);

        // 透传缓存 loader 直接回源
        when(cacheHelper.getOrLoad(anyString(), any(TypeReference.class), any(Duration.class), any(Duration.class), any(Supplier.class)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(4)).get());

        CountDownLatch bothInFlight = new CountDownLatch(2);
        AtomicReference<Boolean> userOnVirtual = new AtomicReference<>();
        AtomicReference<Boolean> tradeOnVirtual = new AtomicReference<>();
        AtomicReference<Long> seenUserInTrade = new AtomicReference<>();
        AtomicReference<String> seenMdcInUser = new AtomicReference<>();

        UserDTO u1 = new UserDTO();
        u1.setId(10L);
        u1.setName("张老师");
        UserDTO u2 = new UserDTO();
        u2.setId(20L);
        u2.setName("李老师");

        when(userClient.queryUserByIds(anyCollection())).thenAnswer(invocation -> {
            userOnVirtual.set(Thread.currentThread().isVirtual());
            seenMdcInUser.set(MDC.get("requestId"));
            awaitParallel(bothInFlight);
            return List.of(u1, u2);
        });

        when(tradeClient.countEnrollNumOfCourse(anyList())).thenAnswer(invocation -> {
            tradeOnVirtual.set(Thread.currentThread().isVirtual());
            seenUserInTrade.set(UserContext.getUser());
            awaitParallel(bothInFlight);
            return Map.of(101L, 88, 102L, 120);
        });

        UserContext.setUser(7L);
        MDC.put("requestId", "course-page-req");

        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            CourseQueryServiceImpl service = new CourseQueryServiceImpl(
                    queryMapper, userClient, tradeClient, draftQueryService, cacheHelper, vtExecutor);

            CoursePageQuery query = new CoursePageQuery();
            query.setPageNo(1);
            query.setPageSize(10);
            query.setStatus(CourseStatus.SHELF.getStatus());

            PageDTO<CoursePageVO> page = service.queryPage(query);
            assertEquals(2L, page.getTotal());
            assertEquals(2, page.getList().size());

            CoursePageVO vo1 = page.getList().get(0);
            assertEquals("张老师", vo1.getUpdaterName());
            assertEquals(88, vo1.getSold());

            CoursePageVO vo2 = page.getList().get(1);
            assertEquals("李老师", vo2.getUpdaterName());
            assertEquals(120, vo2.getSold());

            assertEquals(Boolean.TRUE, userOnVirtual.get());
            assertEquals(Boolean.TRUE, tradeOnVirtual.get());
            assertEquals(7L, seenUserInTrade.get());
            assertEquals("course-page-req", seenMdcInUser.get());
        }
    }

    @Test
    @DisplayName("课程分页查询：updater 为空时跳过更新人查询，仅查询报名人数")
    @SuppressWarnings("unchecked")
    void queryPageSkipsUpdaterLookupWhenNoUpdaterIds() {
        CourseQueryMapper queryMapper = mock(CourseQueryMapper.class);
        UserGrpcClient userClient = mock(UserGrpcClient.class);
        TradeGrpcClient tradeClient = mock(TradeGrpcClient.class);
        CourseDraftQueryService draftQueryService = mock(CourseDraftQueryService.class);
        RedisCacheHelper cacheHelper = mock(RedisCacheHelper.class);

        CoursePageRow row = new CoursePageRow();
        row.setId(201L);
        row.setName("草稿课程");
        row.setUpdater(null);
        row.setStatus(CourseStatus.NO_UP_SHELF.getStatus());

        Page<CoursePageRow> mpPage = new Page<>(1, 10, 1);
        mpPage.setRecords(List.of(row));
        when(queryMapper.selectDraftPage(any(Page.class), any(CoursePageQuery.class))).thenReturn(mpPage);
        when(cacheHelper.getOrLoad(anyString(), any(TypeReference.class), any(Duration.class), any(Duration.class), any(Supplier.class)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(4)).get());
        when(tradeClient.countEnrollNumOfCourse(anyList())).thenReturn(Map.of(201L, 15));

        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            CourseQueryServiceImpl service = new CourseQueryServiceImpl(
                    queryMapper, userClient, tradeClient, draftQueryService, cacheHelper, vtExecutor);

            CoursePageQuery query = new CoursePageQuery();
            query.setPageNo(1);
            query.setPageSize(10);
            query.setStatus(CourseStatus.NO_UP_SHELF.getStatus());

            PageDTO<CoursePageVO> page = service.queryPage(query);
            assertEquals(1, page.getList().size());
            assertNull(page.getList().getFirst().getUpdaterName());
            assertEquals(15, page.getList().getFirst().getSold());
            verify(userClient, never()).queryUserByIds(anyCollection());
        }
    }

    private static void awaitParallel(CountDownLatch latch) {
        latch.countDown();
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS), "跨服务补充查询未能并行启动");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
    }
}
