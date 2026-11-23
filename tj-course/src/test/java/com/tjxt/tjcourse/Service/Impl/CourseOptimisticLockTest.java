package com.tjxt.tjcourse.Service.Impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.tjxt.tjcommon.Autoconfigure.Mybatis.MybatisPlusConfig;
import com.tjxt.tjcommon.Exceptions.OptimisticLockConflictException;
import com.tjxt.tjcourse.Entity.Course;
import com.tjxt.tjcourse.Entity.CourseDraft;
import com.tjxt.tjcourse.Mapper.CourseDraftMapper;
import com.tjxt.tjcourse.Mapper.CourseMapper;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CourseOptimisticLockTest {
    private SqlSessionFactory factory;

    @BeforeEach
    void setUp() throws SQLException {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE course_draft (
                        id BIGINT PRIMARY KEY, name VARCHAR(64), version INT NOT NULL DEFAULT 0, updater BIGINT
                    )
                    """);
            statement.execute("""
                    CREATE TABLE course (
                        id BIGINT PRIMARY KEY, status INT, version INT NOT NULL DEFAULT 0,
                        score INT, view_count BIGINT, deleted INT NOT NULL DEFAULT 0,
                        cover_url VARCHAR(64), purchase_end_time TIMESTAMP, step INT,
                        media_duration INT, section_num INT, publish_time TIMESTAMP,
                        publish_times INT, updater BIGINT
                    )
                    """);
            statement.execute("INSERT INTO course_draft (id, name) VALUES (1, 'original')");
            statement.execute("INSERT INTO course (id, status, version, score, view_count) VALUES (1, 3, 1, 42, 7)");
        }
        MybatisConfiguration configuration = new MybatisConfiguration(
                new Environment("test", new JdbcTransactionFactory(), dataSource));
        var config = new MybatisPlusConfig();
        configuration.addInterceptor(config.mybatisPlusInterceptor(new MybatisPlusConfig.DynamicTableProperties()));
        configuration.addMapper(CourseDraftMapper.class);
        configuration.addMapper(CourseMapper.class);
        factory = new MybatisSqlSessionFactoryBuilder().build(configuration);
    }

    @Test
    void staleDraftCannotOverwriteACommittedEdit() {
        try (var first = factory.openSession(true); var second = factory.openSession(true)) {
            CourseDraftMapper firstMapper = first.getMapper(CourseDraftMapper.class);
            CourseDraftMapper secondMapper = second.getMapper(CourseDraftMapper.class);
            CourseDraft firstEdit = readDraft(firstMapper);
            CourseDraft secondEdit = readDraft(secondMapper);
            assertEquals(0, firstEdit.getVersion());
            assertEquals(firstEdit.getVersion(), secondEdit.getVersion());

            assertEquals(1, firstMapper.updateById(firstEdit.setName("saved")));
            assertEquals(1, firstEdit.getVersion());
            assertEquals(0, secondMapper.updateById(secondEdit.setName("stale")));
            CourseDraft stored = readDraft(secondMapper);
            assertEquals("saved", stored.getName());
            assertEquals(1, stored.getVersion());
        }
    }

    @Test
    void aFailedTransactionCanRetryTheSameVersion() {
        try (var transaction = factory.openSession()) {
            var mapper = transaction.getMapper(CourseDraftMapper.class);
            assertEquals(1, mapper.updateById(new CourseDraft().setId(1L).setVersion(0)));
            transaction.rollback();
        }
        try (var session = factory.openSession(true)) {
            var mapper = session.getMapper(CourseDraftMapper.class);
            assertEquals(0, readDraft(mapper).getVersion());
            assertEquals(1, mapper.updateById(new CourseDraft().setId(1L).setVersion(0)));
        }
    }

    @Test
    void republishKeepsCountersAndRejectsStaleStatusChanges() {
        try (var session = factory.openSession(true)) {
            CourseMapper mapper = session.getMapper(CourseMapper.class);
            Course published = new Course().setId(1L).setVersion(5).setStatus(2).setUpdater(10L);
            assertEquals(1, mapper.incrementViewCount(1L, 2L));
            assertEquals(1, mapper.updateEvaluationScore(1L, 48));
            assertEquals(1, mapper.updatePublishedCourse(published, 1));
            assertEquals(0, mapper.updatePublishedCourse(published, 1));
            assertEquals(0, mapper.updateById(new Course().setId(1L).setVersion(1).setStatus(3)));

            Course stored = mapper.selectOne(Wrappers.lambdaQuery(Course.class)
                    .select(Course::getStatus, Course::getVersion, Course::getViewCount, Course::getScore)
                    .eq(Course::getId, 1L));
            assertEquals(2, stored.getStatus());
            assertEquals(5, stored.getVersion());
            assertEquals(9L, stored.getViewCount());
            assertEquals(48, stored.getScore());
        }
    }

    @Test
    void republishLocksFormalCourseBeforeUpdatingDraft() {
        var courseMapper = mock(CourseMapper.class);
        var draftMapper = mock(CourseDraftMapper.class);
        when(courseMapper.exists(any())).thenReturn(true);
        when(courseMapper.selectOne(any())).thenReturn(new Course().setId(1L));
        var service = new CourseDraftServiceImpl();
        ReflectionTestUtils.setField(service, "courseMapper", courseMapper);
        ReflectionTestUtils.setField(service, "baseMapper", draftMapper);

        assertThrows(OptimisticLockConflictException.class, () -> service.upShelf(1L, 1));

        var order = inOrder(courseMapper, draftMapper);
        order.verify(courseMapper).exists(any());
        order.verify(courseMapper).selectOne(argThat(query -> query.getSqlSegment().endsWith("FOR UPDATE")));
        order.verify(draftMapper).updateById(argThat((CourseDraft draft) -> draft.getVersion() == 1));
    }

    @Test
    void firstPublicationDoesNotLockAnAbsentFormalCourseRow() {
        var courseMapper = mock(CourseMapper.class);
        var draftMapper = mock(CourseDraftMapper.class);
        var service = new CourseDraftServiceImpl();
        ReflectionTestUtils.setField(service, "courseMapper", courseMapper);
        ReflectionTestUtils.setField(service, "baseMapper", draftMapper);

        assertThrows(OptimisticLockConflictException.class, () -> service.upShelf(1L, 1));

        verify(courseMapper).exists(any());
        verify(courseMapper, never()).selectOne(any());
        verify(draftMapper).updateById(argThat((CourseDraft draft) -> draft.getVersion() == 1));
    }

    private CourseDraft readDraft(CourseDraftMapper mapper) {
        return mapper.selectOne(Wrappers.lambdaQuery(CourseDraft.class)
                .select(CourseDraft::getId, CourseDraft::getName, CourseDraft::getVersion)
                .eq(CourseDraft::getId, 1L));
    }
}
