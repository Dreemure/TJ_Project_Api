package com.tjxt.tjlearning.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjlearning.Entity.Note;
import com.tjxt.tjlearning.Mapper.NoteMapper;
import com.tjxt.tjlearning.Model.Query.NoteAdminPageQuery;
import com.tjxt.tjlearning.Model.Query.NotePageQuery;
import com.tjxt.tjlearning.Model.Vo.NoteAdminVO;
import com.tjxt.tjlearning.Model.Vo.NoteVO;
import com.tjxt.tjmicroservice.Cache.CategoryCache;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Client.RemarkGrpcClient;
import com.tjxt.tjmicroservice.Client.SearchGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Constants.LikeBizType;
import com.tjxt.tjmicroservice.Model.Dto.Course.CataSimpleInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NoteServiceFanOutTest {

    @AfterEach
    void cleanContext() {
        UserContext.removeUser();
        MDC.clear();
    }

    @Test
    @DisplayName("管理端笔记分页：4 路跨服务 RPC 并行扇出且透传上下文，与本地被采集统计汇合")
    @SuppressWarnings("unchecked")
    void queryNotePageForAdminFansOutFourRpcsConcurrently() {
        NoteMapper noteMapper = mock(NoteMapper.class);
        CourseGrpcClient courseClient = mock(CourseGrpcClient.class);
        SearchGrpcClient searchClient = mock(SearchGrpcClient.class);
        UserGrpcClient userClient = mock(UserGrpcClient.class);
        RemarkGrpcClient remarkClient = mock(RemarkGrpcClient.class);
        StreamMqHelper mqHelper = mock(StreamMqHelper.class);
        MessageGrpcClient messageClient = mock(MessageGrpcClient.class);
        CategoryCache categoryCache = mock(CategoryCache.class);

        Note note = new Note()
                .setId(10L)
                .setUserId(100L)
                .setAuthorId(100L)
                .setCourseId(200L)
                .setChapterId(300L)
                .setSectionId(400L)
                .setContent("虚拟线程并行扇出笔记");

        Page<Note> dbPage = new Page<>(1, 10, 1);
        dbPage.setRecords(List.of(note));
        when(noteMapper.selectPage(any(Page.class), any(Wrapper.class))).thenReturn(dbPage);
        when(noteMapper.selectMaps(any(Wrapper.class))).thenReturn(List.of(Map.of("noteId", 10L, "cnt", 5L)));

        // 4 个跨服务调用必须同时进入才能放行，确定性验证真实并行扇出
        CountDownLatch allFourInFlight = new CountDownLatch(4);
        AtomicReference<Long> seenUserInRemark = new AtomicReference<>();
        AtomicReference<String> seenMdcInUser = new AtomicReference<>();

        CourseSimpleInfoDTO courseInfo = new CourseSimpleInfoDTO();
        courseInfo.setId(200L);
        courseInfo.setName("Java并发实战");
        when(courseClient.getSimpleInfoList(anyList())).thenAnswer(invocation -> {
            awaitParallel(allFourInFlight);
            return List.of(courseInfo);
        });

        CataSimpleInfoDTO chapter = new CataSimpleInfoDTO();
        chapter.setId(300L);
        chapter.setName("第一章");
        CataSimpleInfoDTO section = new CataSimpleInfoDTO();
        section.setId(400L);
        section.setName("第一节");
        when(courseClient.batchQueryCatalogue(anyList())).thenAnswer(invocation -> {
            awaitParallel(allFourInFlight);
            return List.of(chapter, section);
        });

        UserDTO author = new UserDTO();
        author.setId(100L);
        author.setName("张三");
        when(userClient.queryUserByIds(anyCollection())).thenAnswer(invocation -> {
            seenMdcInUser.set(MDC.get("requestId"));
            awaitParallel(allFourInFlight);
            return List.of(author);
        });

        when(remarkClient.getLikedTimes(anyCollection(), eq(LikeBizType.NOTE))).thenAnswer(invocation -> {
            seenUserInRemark.set(UserContext.getUser());
            awaitParallel(allFourInFlight);
            return Map.of(10L, 12);
        });

        UserContext.setUser(1L);
        MDC.put("requestId", "note-admin-req");

        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            NoteServiceImpl service = new NoteServiceImpl(
                    courseClient, searchClient, userClient, remarkClient,
                    mqHelper, messageClient, categoryCache, vtExecutor);
            ReflectionTestUtils.setField(service, "baseMapper", noteMapper);

            NoteAdminPageQuery query = new NoteAdminPageQuery();
            query.setPageNo(1);
            query.setPageSize(10);

            PageDTO<NoteAdminVO> result = service.queryNotePageForAdmin(query);
            assertEquals(1L, result.getTotal());
            assertEquals(1, result.getList().size());

            NoteAdminVO vo = result.getList().getFirst();
            assertEquals("张三", vo.getAuthorName());
            assertEquals("Java并发实战", vo.getCourseName());
            assertEquals("第一章", vo.getChapterName());
            assertEquals("第一节", vo.getSectionName());
            assertEquals(5, vo.getUsedTimes());
            assertEquals(12, vo.getLikedTimes());

            assertEquals(1L, seenUserInRemark.get());
            assertEquals("note-admin-req", seenMdcInUser.get());
        }
    }

    @Test
    @DisplayName("管理端笔记分页：章节与小节 id 均为空时跳过 batchQueryCatalogue 调用")
    @SuppressWarnings("unchecked")
    void queryNotePageForAdminSkipsCatalogueRpcWhenCsIdsEmpty() {
        NoteMapper noteMapper = mock(NoteMapper.class);
        CourseGrpcClient courseClient = mock(CourseGrpcClient.class);
        SearchGrpcClient searchClient = mock(SearchGrpcClient.class);
        UserGrpcClient userClient = mock(UserGrpcClient.class);
        RemarkGrpcClient remarkClient = mock(RemarkGrpcClient.class);
        StreamMqHelper mqHelper = mock(StreamMqHelper.class);
        MessageGrpcClient messageClient = mock(MessageGrpcClient.class);
        CategoryCache categoryCache = mock(CategoryCache.class);

        Note note = new Note()
                .setId(11L)
                .setUserId(101L)
                .setCourseId(201L)
                .setChapterId(null)
                .setSectionId(null);

        Page<Note> dbPage = new Page<>(1, 10, 1);
        dbPage.setRecords(List.of(note));
        when(noteMapper.selectPage(any(Page.class), any(Wrapper.class))).thenReturn(dbPage);
        when(noteMapper.selectMaps(any(Wrapper.class))).thenReturn(List.of());
        when(courseClient.getSimpleInfoList(anyList())).thenReturn(List.of());
        when(userClient.queryUserByIds(anyCollection())).thenReturn(List.of());
        when(remarkClient.getLikedTimes(anyCollection(), eq(LikeBizType.NOTE))).thenReturn(Map.of());

        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            NoteServiceImpl service = new NoteServiceImpl(
                    courseClient, searchClient, userClient, remarkClient,
                    mqHelper, messageClient, categoryCache, vtExecutor);
            ReflectionTestUtils.setField(service, "baseMapper", noteMapper);

            NoteAdminPageQuery query = new NoteAdminPageQuery();
            query.setPageNo(1);
            query.setPageSize(10);

            PageDTO<NoteAdminVO> result = service.queryNotePageForAdmin(query);
            assertEquals(1, result.getList().size());
            assertNull(result.getList().getFirst().getChapterName());
            assertNull(result.getList().getFirst().getSectionName());
            verify(courseClient, never()).batchQueryCatalogue(anyList());
        }
    }

    @Test
    @DisplayName("学员端笔记分页：3 路跨服务 RPC 并行扇出并透传 UserContext 与 MDC")
    @SuppressWarnings("unchecked")
    void queryNotePageFansOutThreeRpcsConcurrentlyWithUserContext() {
        NoteMapper noteMapper = mock(NoteMapper.class);
        CourseGrpcClient courseClient = mock(CourseGrpcClient.class);
        SearchGrpcClient searchClient = mock(SearchGrpcClient.class);
        UserGrpcClient userClient = mock(UserGrpcClient.class);
        RemarkGrpcClient remarkClient = mock(RemarkGrpcClient.class);
        StreamMqHelper mqHelper = mock(StreamMqHelper.class);
        MessageGrpcClient messageClient = mock(MessageGrpcClient.class);
        CategoryCache categoryCache = mock(CategoryCache.class);

        Note note1 = new Note().setId(1L).setAuthorId(50L).setIsGathered(false).setContent("笔记1");
        Note note2 = new Note().setId(2L).setAuthorId(51L).setIsGathered(true).setContent("笔记2");
        Page<Note> dbPage = new Page<>(1, 10, 2);
        dbPage.setRecords(List.of(note1, note2));
        when(noteMapper.queryNotePageBySectionId(any(Page.class), eq(999L), eq(200L), eq(400L)))
                .thenReturn(dbPage);

        // 3 个跨服务调用必须同时进入才能放行
        CountDownLatch allThreeInFlight = new CountDownLatch(3);
        AtomicReference<Long> seenUserInIsLiked = new AtomicReference<>();
        AtomicReference<String> seenMdcInIsLiked = new AtomicReference<>();

        UserDTO u1 = new UserDTO();
        u1.setId(50L);
        u1.setName("作者A");
        u1.setIcon("a.png");
        UserDTO u2 = new UserDTO();
        u2.setId(51L);
        u2.setName("作者B");
        u2.setIcon("b.png");
        when(userClient.queryUserByIds(anyCollection())).thenAnswer(invocation -> {
            awaitParallel(allThreeInFlight);
            return List.of(u1, u2);
        });

        when(remarkClient.isBizLiked(anyCollection(), eq(LikeBizType.NOTE))).thenAnswer(invocation -> {
            seenUserInIsLiked.set(UserContext.getUser());
            seenMdcInIsLiked.set(MDC.get("requestId"));
            awaitParallel(allThreeInFlight);
            return Set.of(1L);
        });

        when(remarkClient.getLikedTimes(anyCollection(), eq(LikeBizType.NOTE))).thenAnswer(invocation -> {
            awaitParallel(allThreeInFlight);
            return Map.of(1L, 7);
        });

        UserContext.setUser(999L);
        MDC.put("requestId", "note-student-req");

        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            NoteServiceImpl service = new NoteServiceImpl(
                    courseClient, searchClient, userClient, remarkClient,
                    mqHelper, messageClient, categoryCache, vtExecutor);
            ReflectionTestUtils.setField(service, "baseMapper", noteMapper);

            NotePageQuery query = new NotePageQuery();
            query.setPageNo(1);
            query.setPageSize(10);
            query.setCourseId(200L);
            query.setSectionId(400L);
            query.setOnlyMine(false);

            PageDTO<NoteVO> result = service.queryNotePage(query);
            assertEquals(2L, result.getTotal());
            assertEquals(2, result.getList().size());

            NoteVO vo1 = result.getList().get(0);
            assertEquals("作者A", vo1.getAuthorName());
            assertEquals("a.png", vo1.getAuthorIcon());
            assertTrue(vo1.getLiked());
            assertEquals(7, vo1.getLikedTimes());
            assertFalse(vo1.getIsGathered());

            NoteVO vo2 = result.getList().get(1);
            assertEquals("作者B", vo2.getAuthorName());
            assertFalse(vo2.getLiked());
            assertEquals(0, vo2.getLikedTimes());
            assertTrue(vo2.getIsGathered());

            assertEquals(999L, seenUserInIsLiked.get());
            assertEquals("note-student-req", seenMdcInIsLiked.get());
        }
    }

    private static void awaitParallel(CountDownLatch latch) {
        latch.countDown();
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS), "跨服务 RPC 未能并行启动");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
    }
}
