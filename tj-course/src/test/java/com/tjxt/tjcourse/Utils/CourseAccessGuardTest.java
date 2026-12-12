package com.tjxt.tjcourse.Utils;

import com.tjxt.tjcommon.Constants.AuthConstants;
import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjcourse.Entity.CourseCatalogueDraft;
import com.tjxt.tjcourse.Entity.CourseDraft;
import com.tjxt.tjcourse.Entity.CourseTeacherDraft;
import com.tjxt.tjcourse.Mapper.CourseCatalogueDraftMapper;
import com.tjxt.tjcourse.Mapper.CourseCatalogueMapper;
import com.tjxt.tjcourse.Mapper.CourseDraftMapper;
import com.tjxt.tjcourse.Mapper.CourseMapper;
import com.tjxt.tjcourse.Mapper.CourseTeacherDraftMapper;
import com.tjxt.tjcourse.Mapper.CourseTeacherMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 课程管理归属校验：员工全量，教师仅限自己的课程。
 */
@ExtendWith(MockitoExtension.class)
class CourseAccessGuardTest {

    private static final Long TEACHER_ID = 7L;

    private static final Long COURSE_ID = 9L;

    @Mock
    private CourseDraftMapper courseDraftMapper;

    @Mock
    private CourseMapper courseMapper;

    @Mock
    private CourseTeacherDraftMapper courseTeacherDraftMapper;

    @Mock
    private CourseTeacherMapper courseTeacherMapper;

    @Mock
    private CourseCatalogueDraftMapper catalogueDraftMapper;

    @Mock
    private CourseCatalogueMapper catalogueMapper;

    private CourseAccessGuard guard;

    @BeforeEach
    void setUp() {
        guard = new CourseAccessGuard(courseDraftMapper, courseMapper, courseTeacherDraftMapper,
                courseTeacherMapper, catalogueDraftMapper, catalogueMapper);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        UserContext.removeUser();
    }

    @Test
    void staffManagesAnyCourse() {
        login(TEACHER_ID, AuthConstants.ROLE_STAFF);

        guard.requireManage(COURSE_ID);

        verifyNoInteractions(courseDraftMapper, courseMapper, courseTeacherDraftMapper,
                courseTeacherMapper, catalogueDraftMapper, catalogueMapper);
    }

    @Test
    void teacherManagesOwnDraft() {
        login(TEACHER_ID, AuthConstants.ROLE_TEACHER);
        when(courseDraftMapper.selectById(COURSE_ID))
                .thenReturn(new CourseDraft().setCreater(TEACHER_ID));

        guard.requireManage(COURSE_ID);

        verify(courseTeacherDraftMapper, never()).selectList(any());
    }

    @Test
    void teacherManagesCourseWhereListedAsTeacher() {
        login(TEACHER_ID, AuthConstants.ROLE_TEACHER);
        when(courseDraftMapper.selectById(COURSE_ID))
                .thenReturn(new CourseDraft().setCreater(100L));
        when(courseTeacherDraftMapper.selectList(any()))
                .thenReturn(List.of(new CourseTeacherDraft().setCourseId(COURSE_ID).setTeacherId(TEACHER_ID)));

        guard.requireManage(COURSE_ID);

        verify(courseMapper, never()).selectById(any());
    }

    @Test
    void teacherCannotManageOthersCourse() {
        login(TEACHER_ID, AuthConstants.ROLE_TEACHER);
        when(courseDraftMapper.selectById(COURSE_ID))
                .thenReturn(new CourseDraft().setCreater(100L));

        assertThatThrownBy(() -> guard.requireManage(COURSE_ID))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining("无权管理该课程");
    }

    @Test
    void cataIdResolvesToOwnCourse() {
        login(TEACHER_ID, AuthConstants.ROLE_TEACHER);
        when(catalogueDraftMapper.selectById(33L))
                .thenReturn(new CourseCatalogueDraft().setCourseId(COURSE_ID));
        when(courseDraftMapper.selectById(COURSE_ID))
                .thenReturn(new CourseDraft().setCreater(TEACHER_ID));

        guard.requireManageByCataId(33L);

        verify(catalogueMapper, never()).selectById(any());
    }

    @Test
    void studentCannotManageCourse() {
        login(TEACHER_ID, AuthConstants.ROLE_STUDENT);

        assertThatThrownBy(() -> guard.requireManage(COURSE_ID))
                .isInstanceOf(ForbiddenException.class)
                .hasMessageContaining("无权管理该课程");
    }

    private static void login(Long userId, String... roles) {
        UserContext.setUser(userId);
        List<SimpleGrantedAuthority> authorities = Arrays.stream(roles)
                .map(SimpleGrantedAuthority::new)
                .toList();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("u" + userId, null, authorities));
    }
}
