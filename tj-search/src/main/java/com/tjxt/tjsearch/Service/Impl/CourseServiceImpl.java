package com.tjxt.tjsearch.Service.Impl;

import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSearchDTO;
import com.tjxt.tjsearch.Entity.Course;
import com.tjxt.tjsearch.Enums.CourseStatus;
import com.tjxt.tjsearch.Repository.CourseRepository;
import com.tjxt.tjsearch.Service.ICourseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 课程索引同步实现。
 *
 * <p><b>与老项目的差异（依赖替换）</b>：老项目注入的是 Feign 客户端 {@code CourseClient}，
 * 新项目统一走同步 gRPC（{@code CourseGrpcClient#getSearchInfo}）。gRPC 客户端内部已经内聚了降级逻辑
 * —— 调用失败返回 {@code null}，所以这里必须判空后再写索引（老代码也判了 null，语义一致）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseServiceImpl implements ICourseService {

    private final CourseRepository courseRepository;
    private final CourseGrpcClient courseGrpcClient;

    @Override
    public void handleCourseDelete(Long courseId) {
        // 1.直接删除
        courseRepository.deleteById(courseId);
    }

    @Override
    public void handleCourseUp(Long courseId) {
        // 1.根据id查询课程信息（gRPC，失败降级返回 null）
        CourseSearchDTO courseSearchDTO = courseGrpcClient.getSearchInfo(courseId);
        if (courseSearchDTO == null || !courseId.equals(courseSearchDTO.getId())
                || courseSearchDTO.getStatus() == null || courseSearchDTO.getDeleted() == null) {
            log.warn("课程{}索引同步跳过：课程服务未返回完整的索引数据", courseId);
            return;
        }
        if (courseSearchDTO.getStatus() != CourseStatus.ON_THE_MARKET.getValue()
                || courseSearchDTO.getDeleted() != 0) {
            courseRepository.deleteById(courseId);
            return;
        }
        // 2.数据转换
        Course course = BeanUtils.copyBean(courseSearchDTO, Course.class);
        course.setType(courseSearchDTO.getCourseType());
        // 3.写入索引库
        courseRepository.save(course);
    }

    @Override
    public void updateCourseSold(List<Long> courseIds, int amount) {
        courseRepository.incrementSold(courseIds, amount);
    }

    @Override
    public void handleCourseDeletes(List<Long> courseIds) {
        // 1.直接删除
        courseRepository.deleteByIds(courseIds);
    }
}
