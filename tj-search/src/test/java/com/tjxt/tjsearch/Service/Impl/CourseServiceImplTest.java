package com.tjxt.tjsearch.Service.Impl;

import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.RandomUtils;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSearchDTO;
import com.tjxt.tjsearch.Entity.Course;
import com.tjxt.tjsearch.Model.Vo.CourseVO;
import com.tjxt.tjsearch.Repository.CourseRepository;
import com.tjxt.tjsearch.Service.ICourseService;
import com.tjxt.tjsearch.Service.ISearchService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 课程搜索/索引的集成测试（老项目 {@code com.tianji.search.impl.CourseServiceImplTest} 的对应物）。
 *
 * <p><b>依赖替换</b>：老项目注入 Feign 的 {@code CourseClient}，新项目对应同步 gRPC 的
 * {@link CourseGrpcClient}（因此需要 course-service 已启动并开放 11013 通道）。</p>
 *
 * <p><b>为什么不运行</b>：这些用例依赖真实的 ES（{@code localhost:9200}）+ MySQL + Nacos，
 * 属于人工验证脚本；项目日常只做编译校验。</p>
 *
 * <p><b>集成测试</b>：需要 ES / MySQL / Nacos，标了 {@code integration} 标签，
 * 默认不随 {@code mvn test} 执行（根 pom 的 surefire 已排除该标签）；
 * 需要时用 {@code mvn test -DexcludedGroups= -pl tj-search -am} 显式打开。</p>
 */
@Tag("integration")
@SpringBootTest
class CourseServiceImplTest {

    @Autowired
    private ISearchService searchService;

    @Autowired
    private CourseRepository repository;

    @Autowired
    private CourseGrpcClient courseGrpcClient;

    @Autowired
    private ICourseService courseService;

    @Test
    void testTop5Best() {
        List<CourseVO> courseVOS = searchService.queryBestTopN();
        for (CourseVO courseVO : courseVOS) {
            System.out.println("courseVO = " + courseVO);
        }
    }

    @Test
    void testTop5New() {
        List<CourseVO> courseVOS = searchService.queryNewTopN();
        for (CourseVO courseVO : courseVOS) {
            System.out.println("courseVO = " + courseVO);
        }
    }

    @Test
    void testTop5Free() {
        List<CourseVO> courseVOS = searchService.queryFreeTopN();
        for (CourseVO courseVO : courseVOS) {
            System.out.println("courseVO = " + courseVO);
        }
    }

    static List<Long> teachers = List.of(
            1548889371405492225L, 1548940676303970306L,
            1548940777449611265L, 1548940921662365698L,
            1548941239125041153L, 1548941336596471809L
    );

    @Test
    void testLoadCourse() {
        for (long i = 1549025085494521857L; i <= 1549025085494521857L; i++) {
            // 1.根据id查询课程信息（gRPC，失败降级返回 null）
            CourseSearchDTO courseSearchDTO = courseGrpcClient.getSearchInfo(i);
            if (courseSearchDTO == null) {
                return;
            }
            // 2.数据转换
            Course course = BeanUtils.copyBean(courseSearchDTO, Course.class);
            course.setType(courseSearchDTO.getCourseType());
            course.setScore(41 + RandomUtils.randomInt(10));
            course.setSold(0);
            // 3.写入索引库
            repository.save(course);
        }
    }

    @Test
    void testRepository() {
        List<Course> list = new ArrayList<>();

        for (int i = 0; i < 200; i++) {
            LocalDateTime time = LocalDateTime.now().minusDays(RandomUtils.randomInt(20));
            Course course = new Course();
            course.setId(1L + i);
            course.setCategoryIdLv1(1001L);
            course.setCategoryIdLv2(2000L + RandomUtils.randomInt(1,9));
            course.setCategoryIdLv3(3007L);
            course.setCoverUrl("default-cover-url.jpg");
            course.setFree(RandomUtils.randomBoolean());
            course.setName("Java实战课");
            course.setPublishTime(time);
            course.setScore(30 + RandomUtils.randomInt(20));
            course.setSections(10 + RandomUtils.randomInt(10));
            course.setSold(200 + RandomUtils.randomInt(1000));
            course.setTeacher(teachers.get(RandomUtils.randomInt(5)));
            course.setType(2);
            list.add(course);
        }

        repository.saveAll(list);
    }
}
