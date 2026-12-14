package com.tjxt.tjxeam.Service.Impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.DbException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjxeam.Constats.ExamConstants;
import com.tjxt.tjxeam.Constats.ExamErrorInfo;
import com.tjxt.tjxeam.Constats.QuestionType;
import com.tjxt.tjxeam.Entity.ExamRecordDetail;
import com.tjxt.tjxeam.Entity.Question;
import com.tjxt.tjxeam.Entity.QuestionBiz;
import com.tjxt.tjxeam.Entity.QuestionDetail;
import com.tjxt.tjxeam.Mapper.ExamRecordMapper;
import com.tjxt.tjxeam.Mapper.QuestionBizMapper;
import com.tjxt.tjxeam.Model.Dto.ExamDetailFormDTO;
import com.tjxt.tjxeam.Model.Dto.ExamSubmitDTO;
import com.tjxt.tjxeam.Model.Vo.ExamResultVO;
import com.tjxt.tjxeam.Service.IExamRecordDetailService;
import com.tjxt.tjxeam.Service.IQuestionBizService;
import com.tjxt.tjxeam.Service.IQuestionDetailService;
import com.tjxt.tjxeam.Service.IQuestionService;
import org.apache.ibatis.mapping.Environment;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExamRecordSubmissionTest {
    private final IExamRecordDetailService details = mock(IExamRecordDetailService.class);
    private final IQuestionBizService bizService = mock(IQuestionBizService.class);
    private final IQuestionService questions = mock(IQuestionService.class);
    private final IQuestionDetailService questionDetails = mock(IQuestionDetailService.class);
    private final ExamRecordServiceImpl service = new ExamRecordServiceImpl(
            bizService, questions, questionDetails, details, mock(CourseGrpcClient.class));
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private final QuestionBizMapper questionMapper = mock(QuestionBizMapper.class);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
        jdbc = new JdbcTemplate(dataSource);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        jdbc.execute("""
                CREATE TABLE exam_record (
                  id BIGINT PRIMARY KEY, user_id BIGINT, course_id BIGINT, course_name VARCHAR(64),
                  section_id BIGINT, section_name VARCHAR(64), exam_name VARCHAR(64), exam_type INT,
                  score INT, total_score INT, passed BOOLEAN, status INT, reviewer_id BIGINT,
                  review_time TIMESTAMP, duration INT,
                  commit_time TIMESTAMP, create_time TIMESTAMP, update_time TIMESTAMP
                )
                """);
        jdbc.execute("""
                CREATE TABLE exam_record_detail (
                  record_id BIGINT, question_id BIGINT, score INT, max_score INT, is_correct BOOLEAN
                )
                """);
        jdbc.update("INSERT INTO exam_record (id, user_id, section_id, status, create_time) VALUES (1, 10, 20, 0, CURRENT_TIMESTAMP)");

        MybatisConfiguration config = new MybatisConfiguration(
                new Environment("test", new SpringManagedTransactionFactory(), dataSource));
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(ExamRecordMapper.class);
        var factory = new MybatisSqlSessionFactoryBuilder().build(config);
        ReflectionTestUtils.setField(service, "baseMapper", new SqlSessionTemplate(factory).getMapper(ExamRecordMapper.class));

        when(bizService.lambdaQuery()).thenAnswer(call -> new LambdaQueryChainWrapper<>(questionMapper));
        when(questionMapper.selectList(any())).thenReturn(List.of(new QuestionBiz().setQuestionId(42L)));
        when(questions.listByIds(anyCollection())).thenReturn(List.of(new Question()
                .setId(42L).setType(QuestionType.RADIO.getValue()).setScore(10)));
        when(questionDetails.listByIds(anyCollection()))
                .thenReturn(List.of(new QuestionDetail().setId(42L).setAnswer("1")));
        when(details.remove(any(Wrapper.class)))
                .thenAnswer(call -> jdbc.update("DELETE FROM exam_record_detail WHERE record_id = 1") > 0);
    }

    @Test
    void concurrentSubmissionsSaveOnlyTheWinningScoreAndDetails() throws Exception {
        CyclicBarrier bothReadOpenExam = new CyclicBarrier(2);
        when(questionMapper.selectList(any())).thenAnswer(call -> {
            bothReadOpenExam.await(10, TimeUnit.SECONDS);
            return List.of(new QuestionBiz().setQuestionId(42L));
        });
        when(details.saveBatch(anyCollection())).thenAnswer(call -> {
            Collection<ExamRecordDetail> rows = call.getArgument(0);
            for (ExamRecordDetail row : rows) {
                jdbc.update("INSERT INTO exam_record_detail VALUES (?, ?, ?, ?, ?)",
                        row.getRecordId(), row.getQuestionId(), row.getScore(), row.getMaxScore(), row.getIsCorrect());
            }
            return true;
        });

        try (var executor = Executors.newFixedThreadPool(2)) {
            var correct = executor.submit(() -> submitOrRejectDuplicate("1"));
            var incorrect = executor.submit(() -> submitOrRejectDuplicate("2"));
            Integer correctScore = correct.get(20, TimeUnit.SECONDS);
            Integer incorrectScore = incorrect.get(20, TimeUnit.SECONDS);
            int score = jdbc.queryForObject("SELECT score FROM exam_record WHERE id = 1", Integer.class);
            if (correctScore != null) {
                assertEquals(10, score);
                assertNull(incorrectScore);
            } else {
                assertEquals(0, incorrectScore);
                assertEquals(0, score);
            }
            assertEquals(List.of(score), jdbc.queryForList("SELECT score FROM exam_record_detail", Integer.class));
        }
    }

    @Test
    void detailWriteFailureRollsBackSubmissionAndKeepsPreviousDetails() {
        jdbc.update("INSERT INTO exam_record_detail VALUES (1, 42, 5, 10, TRUE)");
        when(details.saveBatch(anyCollection())).thenReturn(false);

        assertThrows(DbException.class, () -> submit("1"));

        assertNull(jdbc.queryForObject("SELECT commit_time FROM exam_record WHERE id = 1", Object.class));
        assertEquals(List.of(5), jdbc.queryForList("SELECT score FROM exam_record_detail", Integer.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void subjectiveExamMarksPendingReviewWithNullPassedAndSavesMaxScore() {
        when(questionMapper.selectList(any())).thenReturn(List.of(
                new QuestionBiz().setQuestionId(42L),
                new QuestionBiz().setQuestionId(43L)));
        when(questions.listByIds(anyCollection())).thenReturn(List.of(
                new Question().setId(42L).setType(QuestionType.RADIO.getValue()).setScore(10),
                new Question().setId(43L).setType(QuestionType.SUBJECTIVE.getValue()).setScore(20)));
        when(questionDetails.listByIds(anyCollection())).thenReturn(List.of(
                new QuestionDetail().setId(42L).setAnswer("1"),
                new QuestionDetail().setId(43L).setAnswer("参考要点")));
        when(details.saveBatch(anyCollection())).thenAnswer(call -> {
            Collection<ExamRecordDetail> rows = call.getArgument(0);
            for (ExamRecordDetail row : rows) {
                jdbc.update("INSERT INTO exam_record_detail VALUES (?, ?, ?, ?, ?)",
                        row.getRecordId(), row.getQuestionId(), row.getScore(), row.getMaxScore(), row.getIsCorrect());
            }
            return true;
        });

        UserContext.setUser(10L);
        ExamResultVO result;
        try {
            ExamSubmitDTO request = new ExamSubmitDTO().setId(1L).setExamDetails(List.of(
                    new ExamDetailFormDTO().setQuestionId(42L).setAnswer("1"),
                    new ExamDetailFormDTO().setQuestionId(43L).setAnswer("我的主观题回答")));
            result = transaction.execute(status -> service.submitExam(request));
        } finally {
            UserContext.removeUser();
        }

        assertEquals(10, result.getScore());
        assertEquals(30, result.getTotalScore());
        assertNull(result.getPassed());
        assertEquals(ExamConstants.RECORD_STATUS_PENDING_REVIEW, result.getStatus());
        assertEquals(1, result.getPendingSubjectiveCount());

        var recordRow = jdbc.queryForMap("SELECT score, total_score, passed, status FROM exam_record WHERE id = 1");
        assertEquals(10, ((Number) recordRow.get("score")).intValue());
        assertEquals(30, ((Number) recordRow.get("total_score")).intValue());
        assertNull(recordRow.get("passed"));
        assertEquals(ExamConstants.RECORD_STATUS_PENDING_REVIEW, ((Number) recordRow.get("status")).intValue());

        var subjectiveRow = jdbc.queryForMap(
                "SELECT score, max_score, is_correct FROM exam_record_detail WHERE question_id = 43");
        assertEquals(0, ((Number) subjectiveRow.get("score")).intValue());
        assertEquals(20, ((Number) subjectiveRow.get("max_score")).intValue());
        assertNull(subjectiveRow.get("is_correct"));

        var objectiveRow = jdbc.queryForMap(
                "SELECT score, max_score, is_correct FROM exam_record_detail WHERE question_id = 42");
        assertEquals(10, ((Number) objectiveRow.get("score")).intValue());
        assertEquals(10, ((Number) objectiveRow.get("max_score")).intValue());
        assertTrue((Boolean) objectiveRow.get("is_correct"));
    }

    private Integer submitOrRejectDuplicate(String answer) {
        try {
            return submit(answer);
        } catch (BadRequestException e) {
            assertEquals(ExamErrorInfo.EXAM_RECORD_COMMITTED, e.getMessage());
            return null;
        }
    }

    private int submit(String answer) {
        UserContext.setUser(10L);
        try {
            ExamSubmitDTO request = new ExamSubmitDTO().setId(1L).setExamDetails(List.of(
                    new ExamDetailFormDTO().setQuestionId(42L).setAnswer(answer)));
            return transaction.execute(status -> service.submitExam(request).getScore());
        } finally {
            UserContext.removeUser();
        }
    }
}
