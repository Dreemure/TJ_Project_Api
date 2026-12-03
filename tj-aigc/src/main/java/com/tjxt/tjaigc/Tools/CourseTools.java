package com.tjxt.tjaigc.Tools;

import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Client.SearchGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseFullInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 通过现有 gRPC 服务搜索课程、查询课程详情。
 */
@Component
@RequiredArgsConstructor
public class CourseTools {
    private final CourseGrpcClient courseClient;
    private final SearchGrpcClient searchClient;

    /**
     * 搜索可推荐给用户的课程。
     *
     * @param keyword 搜索关键词
     * @return 课程简要信息列表
     */
    public List<CourseSimpleInfoDTO> searchCourses(String keyword) {
        if (keyword == null || keyword.isBlank() || keyword.length() > 100) {
            throw new BadRequestException("搜索词无效");
        }
        List<Long> courseIds =
                searchClient.queryCoursesIdByName(keyword).stream().limit(8).toList();
        if (courseIds.isEmpty()) {
            return List.of();
        }
        return courseClient.getSimpleInfoList(courseIds);
    }

    /**
     * 查询课程详情供助手工具使用。
     *
     * @param courseId 课程ID
     * @return 课程完整信息
     */
    public CourseFullInfoDTO courseInfo(long courseId) {
        CourseFullInfoDTO course = courseClient.getCourseInfoById(courseId, false, false);
        if (course == null) {
            throw new BadRequestException("课程不存在或暂时无法查询");
        }
        return course;
    }
}
