package com.tjxt.tjxeam.Service.Impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.AigcGrpcClient;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeItemDTO;
import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeSuggestionDTO;
import com.tjxt.tjxeam.Constats.ExamConstants;
import com.tjxt.tjxeam.Constats.ExamErrorInfo;
import com.tjxt.tjxeam.Constats.QuestionType;
import com.tjxt.tjxeam.Mapper.ExamRecordDetailMapper;
import com.tjxt.tjxeam.Mapper.ExamRecordMapper;
import com.tjxt.tjxeam.Model.Dto.ExamReviewItemDTO;
import com.tjxt.tjxeam.Model.Dto.ExamReviewSubmitDTO;
import com.tjxt.tjxeam.Model.Vo.ExamAiSuggestionVO;
import com.tjxt.tjxeam.Model.Vo.ExamResultVO;
import com.tjxt.tjxeam.Service.IQuestionBizService;
import com.tjxt.tjxeam.Service.IQuestionDetailService;
import com.tjxt.tjxeam.Service.IQuestionService;
import org.apache.ibatis.mapping.Environment;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 教师端主观题人工批阅（含并发抢占、事务后通知、AI 建议分）测试。
 */
class ExamReviewServiceTest {

    private final UserGrpcClient userGrpcClient = mock(UserGrpcClient.class);
    private final MessageGrpcClient messageGrpcClient = mock(MessageGrpcClient.class);
    private final AigcGrpcClient aigcGrpcClient = mock(AigcGrpcClient.class);

    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private ExamReviewServiceImpl reviewService;

    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
        jdbc = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

        jdbc.execute("""
                CREATE TABLE exam_record (
                  id BIGINT PRIMARY KEY, user_id BIGINT, course_id BIGINT, course_name VARCHAR(128),
                  section_id BIGINT, section_name VARCHAR(128), exam_name VARCHAR(128), exam_type INT,
                  score INT, total_score INT, passed BOOLEAN, status INT, reviewer_id BIGINT,
                  review_time TIMESTAMP, duration INT,
                  commit_time TIMESTAMP, create_time TIMESTAMP, update_time TIMESTAMP
                )
                """);
        jdbc.execute("""
                CREATE TABLE exam_record_detail (
                  id BIGINT PRIMARY KEY, record_id BIGINT, question_id BIGINT,
                  question_name VARCHAR(512), question_type INT, options VARCHAR(1024),
                  answer VARCHAR(2000), correct_answer VARCHAR(512), analysis VARCHAR(1024),
                  score INT, max_score INT, is_correct BOOLEAN, review_comment VARCHAR(500),
                  create_time TIMESTAMP
                )
                """);

        // 一份待批阅试卷：客观题 10/10 + 主观题(满分 20) 待批阅，当前 total_score=30，status=2，passed=NULL
        jdbc.update("""
                INSERT INTO exam_record
                  (id, user_id, course_id, course_name, section_id, section_name, exam_name, exam_type,
                   score, total_score, passed, status, duration, commit_time, create_time, update_time)
                VALUES
                  (1, 10, 100, 'Java核心技术', 20, '多线程基础', '多线程基础', 2,
                   10, 30, NULL, 2, 120, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """);
        jdbc.update("""
                INSERT INTO exam_record_detail
                  (id, record_id, question_id, question_name, question_type, answer, correct_answer, analysis,
                   score, max_score, is_correct, review_comment, create_time)
                VALUES
                  (101, 1, 1001, '单选题', 1, '1', '1', '解析1', 10, 10, TRUE, NULL, CURRENT_TIMESTAMP),
                  (102, 1, 1002, '请简述 volatile 的作用', 5, '保证可见性与禁止指令重排', '可见性、有序性', '不保证原子性', 0, 20, NULL, NULL, CURRENT_TIMESTAMP)
                """);

        MybatisConfiguration config = new MybatisConfiguration(
                new Environment("test", new SpringManagedTransactionFactory(), dataSource));
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(ExamRecordMapper.class);
        config.addMapper(ExamRecordDetailMapper.class);
        var factory = new MybatisSqlSessionFactoryBuilder().build(config);
        SqlSessionTemplate sessionTemplate = new SqlSessionTemplate(factory);

        ExamRecordDetailServiceImpl detailService = new ExamRecordDetailServiceImpl();
        ReflectionTestUtils.setField(detailService, "baseMapper", sessionTemplate.getMapper(ExamRecordDetailMapper.class));

        ExamRecordServiceImpl recordService = new ExamRecordServiceImpl(
                mock(IQuestionBizService.class),
                mock(IQuestionService.class),
                mock(IQuestionDetailService.class),
                detailService,
                mock(CourseGrpcClient.class));
        ReflectionTestUtils.setField(recordService, "baseMapper", sessionTemplate.getMapper(ExamRecordMapper.class));

        reviewService = new ExamReviewServiceImpl(
                recordService, detailService, userGrpcClient, messageGrpcClient, aigcGrpcClient);
    }

    @Test
    @DisplayName("提交批阅：重算总分与通过状态、回写明细评语，并在事务提交后通知学员")
    void submitReviewRecalculatesScoreUpdatesDetailsAndNotifiesStudentAfterCommit() {
        ExamResultVO result = executeReview(99L, 1L, List.of(
                new ExamReviewItemDTO().setDetailId(102L).setScore(15).setComment("  要点完整，表达清晰  ")));

        assertEquals(25, result.getScore());
        assertEquals(30, result.getTotalScore());
        assertEquals(Boolean.TRUE, result.getPassed());
        assertEquals(ExamConstants.RECORD_STATUS_REVIEWED, result.getStatus());
        assertEquals(0, result.getPendingSubjectiveCount());

        var recordRow = jdbc.queryForMap(
                "SELECT score, passed, status, reviewer_id, review_time FROM exam_record WHERE id = 1");
        assertEquals(25, ((Number) recordRow.get("score")).intValue());
        assertEquals(Boolean.TRUE, recordRow.get("passed"));
        assertEquals(ExamConstants.RECORD_STATUS_REVIEWED, ((Number) recordRow.get("status")).intValue());
        assertEquals(99L, ((Number) recordRow.get("reviewer_id")).longValue());
        assertNotNull(recordRow.get("review_time"));

        var detailRow = jdbc.queryForMap(
                "SELECT score, is_correct, review_comment FROM exam_record_detail WHERE id = 102");
        assertEquals(15, ((Number) detailRow.get("score")).intValue());
        assertEquals(Boolean.TRUE, detailRow.get("is_correct"));
        assertEquals("要点完整，表达清晰", detailRow.get("review_comment"));

        verify(messageGrpcClient, times(1)).createInboxNoticeAsync(
                eq(10L),
                eq(InboxNoticeType.SYSTEM),
                eq("主观题已批阅完成"),
                anyString(),
                eq(1L),
                eq(InboxJumpType.EXAM),
                eq("100"));
    }

    @Test
    @DisplayName("批阅参数校验：越界得分、重复题、非主观题、漏批主观题均拒绝")
    void submitReviewValidatesInputsStrictly() {
        // 超过满分 20
        BadRequestException overMax = assertThrows(BadRequestException.class, () ->
                executeReview(99L, 1L, List.of(new ExamReviewItemDTO().setDetailId(102L).setScore(21))));
        assertEquals(ExamErrorInfo.REVIEW_SCORE_OUT_OF_RANGE, overMax.getMessage());

        // 负分
        BadRequestException negative = assertThrows(BadRequestException.class, () ->
                executeReview(99L, 1L, List.of(new ExamReviewItemDTO().setDetailId(102L).setScore(-1))));
        assertEquals(ExamErrorInfo.REVIEW_SCORE_OUT_OF_RANGE, negative.getMessage());

        // 传入客观题 detailId
        BadRequestException nonSubjective = assertThrows(BadRequestException.class, () ->
                executeReview(99L, 1L, List.of(new ExamReviewItemDTO().setDetailId(101L).setScore(10))));
        assertEquals(ExamErrorInfo.REVIEW_DETAIL_NOT_SUBJECTIVE, nonSubjective.getMessage());

        // 重复提交同一主观题
        BadRequestException duplicate = assertThrows(BadRequestException.class, () ->
                executeReview(99L, 1L, List.of(
                        new ExamReviewItemDTO().setDetailId(102L).setScore(10),
                        new ExamReviewItemDTO().setDetailId(102L).setScore(12))));
        assertEquals(ExamErrorInfo.REVIEW_DUPLICATE_DETAIL, duplicate.getMessage());

        // 再加一道主观题后只提交一道 -> 漏批拒绝
        jdbc.update("""
                INSERT INTO exam_record_detail
                  (id, record_id, question_id, question_name, question_type, answer, score, max_score, create_time)
                VALUES
                  (103, 1, 1003, '第二道主观题', 5, '回答', 0, 10, CURRENT_TIMESTAMP)
                """);
        BadRequestException incomplete = assertThrows(BadRequestException.class, () ->
                executeReview(99L, 1L, List.of(new ExamReviewItemDTO().setDetailId(102L).setScore(10))));
        assertEquals(ExamErrorInfo.REVIEW_INCOMPLETE, incomplete.getMessage());
    }

    @Test
    @DisplayName("并发批阅：两名教师同时提交同一份试卷，仅一人胜出且只发一次通知")
    void concurrentReviewSubmissionsAllowOnlyOneWinner() throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var teacherA = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return submitOrNull(99L, 18, "老师A评语");
            });
            var teacherB = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return submitOrNull(100L, 12, "老师B评语");
            });
            ExamResultVO resA = teacherA.get(20, TimeUnit.SECONDS);
            ExamResultVO resB = teacherB.get(20, TimeUnit.SECONDS);
            assertTrue((resA != null) ^ (resB != null), "并发批阅必须有且仅有一名老师成功");

            int winningScore = resA != null ? 28 : 22;
            long winningReviewer = resA != null ? 99L : 100L;
            assertEquals(winningScore, jdbc.queryForObject("SELECT score FROM exam_record WHERE id = 1", Integer.class));
            assertEquals(winningReviewer, jdbc.queryForObject("SELECT reviewer_id FROM exam_record WHERE id = 1", Long.class));
            verify(messageGrpcClient, times(1))
                    .createInboxNoticeAsync(anyLong(), anyInt(), anyString(), anyString(), anyLong(), anyString(), any());
        }
    }

    @Test
    @DisplayName("消息服务异常不阻断批阅主流程")
    void notificationFailureDoesNotFailReviewSubmission() {
        doThrow(new RuntimeException("message-service down"))
                .when(messageGrpcClient)
                .createInboxNoticeAsync(anyLong(), anyInt(), anyString(), anyString(), anyLong(), anyString(), any());

        ExamResultVO result = executeReview(99L, 1L, List.of(
                new ExamReviewItemDTO().setDetailId(102L).setScore(8).setComment("部分正确")));

        assertEquals(18, result.getScore());
        assertEquals(Boolean.TRUE, result.getPassed());
        assertEquals(ExamConstants.RECORD_STATUS_REVIEWED,
                jdbc.queryForObject("SELECT status FROM exam_record WHERE id = 1", Integer.class));
    }

    @Test
    @DisplayName("AI 建议分：只发送主观题、夹紧越界分数、且不修改试卷状态")
    @SuppressWarnings("unchecked")
    void suggestSubjectiveGradesCallsAigcAndClampsScoreWithoutMutatingRecord() {
        when(aigcGrpcClient.gradeSubjectiveQuestions(eq(99L), anyList()))
                .thenReturn(List.of(new SubjectiveGradeSuggestionDTO()
                        .setDetailId(102L)
                        .setSuggestedScore(999)
                        .setSuggestedComment("回答覆盖了核心要点")));

        UserContext.setUser(99L);
        List<ExamAiSuggestionVO> suggestions;
        try {
            suggestions = reviewService.suggestSubjectiveGrades(1L);
        } finally {
            UserContext.removeUser();
        }

        ArgumentCaptor<List<SubjectiveGradeItemDTO>> captor = ArgumentCaptor.forClass(List.class);
        verify(aigcGrpcClient).gradeSubjectiveQuestions(eq(99L), captor.capture());
        assertEquals(1, captor.getValue().size(), "只应把主观题发给 AIGC，不包含客观题");
        assertEquals(102L, captor.getValue().getFirst().getDetailId());
        assertEquals(20, captor.getValue().getFirst().getMaxScore());

        assertEquals(1, suggestions.size());
        assertEquals(102L, suggestions.getFirst().getDetailId());
        assertEquals(20, suggestions.getFirst().getSuggestedScore(), "越界建议分必须夹紧到本题满分");
        assertEquals("回答覆盖了核心要点", suggestions.getFirst().getSuggestedComment());

        // 试卷仍处于待批阅状态，passed 仍为 NULL
        var row = jdbc.queryForMap("SELECT status, passed FROM exam_record WHERE id = 1");
        assertEquals(ExamConstants.RECORD_STATUS_PENDING_REVIEW, ((Number) row.get("status")).intValue());
        assertNull(row.get("passed"));
    }

    private ExamResultVO submitOrNull(Long reviewerId, int score, String comment) {
        try {
            return executeReview(reviewerId, 1L, List.of(
                    new ExamReviewItemDTO().setDetailId(102L).setScore(score).setComment(comment)));
        } catch (BadRequestException e) {
            assertEquals(ExamErrorInfo.EXAM_RECORD_NOT_PENDING_REVIEW, e.getMessage());
            return null;
        }
    }

    private ExamResultVO executeReview(Long reviewerId, Long recordId, List<ExamReviewItemDTO> items) {
        UserContext.setUser(reviewerId);
        try {
            ExamReviewSubmitDTO dto = new ExamReviewSubmitDTO().setItems(items);
            return transaction.execute(status -> reviewService.submitReview(recordId, dto));
        } finally {
            UserContext.removeUser();
        }
    }
}
