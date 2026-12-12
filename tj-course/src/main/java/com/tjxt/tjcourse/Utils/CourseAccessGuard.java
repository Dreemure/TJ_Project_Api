package com.tjxt.tjcourse.Utils;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.tjxt.tjcommon.Constants.AuthConstants;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjcourse.Entity.Course;
import com.tjxt.tjcourse.Entity.CourseCatalogue;
import com.tjxt.tjcourse.Entity.CourseCatalogueDraft;
import com.tjxt.tjcourse.Entity.CourseDraft;
import com.tjxt.tjcourse.Entity.CourseTeacher;
import com.tjxt.tjcourse.Entity.CourseTeacherDraft;
import com.tjxt.tjcourse.Mapper.CourseCatalogueDraftMapper;
import com.tjxt.tjcourse.Mapper.CourseCatalogueMapper;
import com.tjxt.tjcourse.Mapper.CourseDraftMapper;
import com.tjxt.tjcourse.Mapper.CourseMapper;
import com.tjxt.tjcourse.Mapper.CourseTeacherDraftMapper;
import com.tjxt.tjcourse.Mapper.CourseTeacherMapper;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 课程管理权限：员工可管理全部课程，教师只能管理自己的课程（含草稿）。
 * <p>归属按"草稿的创建人 → 草稿关联教师 → 已发布课程的创建人/关联教师"的顺序判断；
 * 章节/小节类接口先用 cataId 反查课程，再走同一套判断。</p>
 */
@Component
public class CourseAccessGuard {

    private final CourseDraftMapper courseDraftMapper;

    private final CourseMapper courseMapper;

    private final CourseTeacherDraftMapper courseTeacherDraftMapper;

    private final CourseTeacherMapper courseTeacherMapper;

    private final CourseCatalogueDraftMapper catalogueDraftMapper;

    private final CourseCatalogueMapper catalogueMapper;

    public CourseAccessGuard(CourseDraftMapper courseDraftMapper, CourseMapper courseMapper,
                             CourseTeacherDraftMapper courseTeacherDraftMapper,
                             CourseTeacherMapper courseTeacherMapper,
                             CourseCatalogueDraftMapper catalogueDraftMapper,
                             CourseCatalogueMapper catalogueMapper) {
        this.courseDraftMapper = courseDraftMapper;
        this.courseMapper = courseMapper;
        this.courseTeacherDraftMapper = courseTeacherDraftMapper;
        this.courseTeacherMapper = courseTeacherMapper;
        this.catalogueDraftMapper = catalogueDraftMapper;
        this.catalogueMapper = catalogueMapper;
    }

    /**
     * 校验当前用户能管理指定课程：新建课程（id 为空）不校验归属。
     */
    public void requireManageIfUpdate(Long courseId) {
        if (courseId != null) {
            requireManage(courseId);
        }
    }

    /**
     * 校验当前用户能管理指定课程。
     */
    public void requireManage(Long courseId) {
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new ForbiddenException("请先登录");
        }
        if (hasRole(AuthConstants.ROLE_STAFF)) {
            return;
        }
        if (!hasRole(AuthConstants.ROLE_TEACHER)) {
            throw new ForbiddenException("无权管理该课程");
        }
        if (courseId == null) {
            throw new BadRequestException("缺少课程 id");
        }
        if (ownsDraft(courseId, userId) || ownsPublished(courseId, userId)) {
            return;
        }
        throw new ForbiddenException("无权管理该课程");
    }

    /**
     * 章节、小节、练习类接口：先用 id 反查所属课程，再校验课程归属。
     */
    public void requireManageByCataId(Long cataId) {
        if (cataId == null) {
            throw new BadRequestException("缺少章节 id");
        }
        Long courseId = null;
        CourseCatalogueDraft draft = catalogueDraftMapper.selectById(cataId);
        if (draft != null) {
            courseId = draft.getCourseId();
        } else {
            CourseCatalogue cata = catalogueMapper.selectById(cataId);
            if (cata != null) {
                courseId = cata.getCourseId();
            }
        }
        if (courseId == null) {
            throw new ForbiddenException("无权管理该课程");
        }
        requireManage(courseId);
    }

    private boolean ownsDraft(Long courseId, Long userId) {
        CourseDraft draft = courseDraftMapper.selectById(courseId);
        if (draft == null) {
            return false;
        }
        if (Objects.equals(draft.getCreater(), userId)) {
            return true;
        }
        return courseTeacherDraftMapper.selectList(
                        Wrappers.lambdaQuery(CourseTeacherDraft.class)
                                .eq(CourseTeacherDraft::getCourseId, courseId)
                                .eq(CourseTeacherDraft::getTeacherId, userId))
                .stream()
                .findAny()
                .isPresent();
    }

    private boolean ownsPublished(Long courseId, Long userId) {
        Course course = courseMapper.selectById(courseId);
        if (course == null) {
            return false;
        }
        if (Objects.equals(course.getCreater(), userId)) {
            return true;
        }
        return courseTeacherMapper.selectList(
                        Wrappers.lambdaQuery(CourseTeacher.class)
                                .eq(CourseTeacher::getCourseId, courseId)
                                .eq(CourseTeacher::getTeacherId, userId))
                .stream()
                .findAny()
                .isPresent();
    }

    private static boolean hasRole(String role) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null) {
            return false;
        }
        return authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(role::equals);
    }
}
