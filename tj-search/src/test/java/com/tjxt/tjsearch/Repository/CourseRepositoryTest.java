package com.tjxt.tjsearch.Repository;

import com.tjxt.tjcommon.Utils.RandomUtils;
import com.tjxt.tjsearch.Entity.Course;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 课程索引仓储的集成测试（老项目 {@code com.tianji.search.repository.CourseRepositoryTest} 的对应物）。
 *
 * <p><b>为什么原样移植但从不运行</b>：这些用例需要真实的 Elasticsearch（{@code localhost:9200}）
 * 才能通过，属于"人工验证索引读写"的脚本，不是可重复的单元测试。
 * 项目日常校验只做 {@code mvn compile} / {@code test-compile}，不会执行它们。</p>
 *
 * <p><b>集成测试</b>：需要 ES / MySQL / Nacos，标了 {@code integration} 标签，
 * 默认不随 {@code mvn test} 执行（根 pom 的 surefire 已排除该标签）；
 * 需要时用 {@code mvn test -DexcludedGroups= -pl tj-search -am} 显式打开。</p>
 */
@Tag("integration")
@SpringBootTest
class CourseRepositoryTest {

    @Autowired
    private CourseRepository repository;

    @Test
    void save() {
        LocalDateTime time = LocalDateTime.now().minusDays(RandomUtils.randomInt(20));
        Course course = new Course();
        course.setId(1204101L);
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
        course.setTeacher(1548889371405492225L);
        course.setType(2);
        repository.save(course);
    }

    @Test
    void deleteById() {
        repository.deleteById(1204101L);
    }

    @Test
    void findById() {
        Optional<Course> op = repository.findById(1204101L);
        op.ifPresent(System.out::println);
    }

    @Test
    void updateById() {
    }

    @Test
    void increment() {
        repository.increment(1204101L, "sold", -1);
    }
}
