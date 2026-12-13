package com.tjxt.tjsearch.Mq;

import com.tjxt.tjsearch.Service.ICourseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Consumer;

/**
 * 消费课程上架、下架与过期事件，查询课程数据后更新或删除搜索文档。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class CourseEventListener {

    private final ICourseService courseService;

    /**
     * 课程上架：把课程写入 ES 索引。
     * @return 消费者
     */
    @Bean
    public Consumer<Long> listenCourseUp() {
        return courseId -> {
            // 1.健壮性处理：MQ 消息体是外部输入，必须判空
            if (courseId == null) {
                log.error("接收到MQ消息有误，课程id为空（course.up）");
                return;
            }
            log.debug("监听到课程{}上架", courseId);
            courseService.handleCourseUp(courseId);
        };
    }

    /**
     * 课程下架：从 ES 索引删除。
     * @return 消费者
     */
    @Bean
    public Consumer<Long> listenCourseDown() {
        return courseId -> {
            if (courseId == null) {
                log.error("接收到MQ消息有误，课程id为空（course.down）");
                return;
            }
            log.debug("监听到课程{}下架", courseId);
            courseService.handleCourseDelete(courseId);
        };
    }

    /**
     * 课程删除：从 ES 索引删除，避免已删课程残留在搜索结果里。
     * @return 消费者
     */
    @Bean
    public Consumer<Long> listenCourseDelete() {
        return courseId -> {
            if (courseId == null) {
                log.error("接收到MQ消息有误，课程id为空（course.delete）");
                return;
            }
            log.debug("监听到课程{}删除", courseId);
            courseService.handleCourseDelete(courseId);
        };
    }

    /**
     * 课程完结：与下架同样处理（老代码就是复用 handleCourseDelete）。
     * @return 消费者
     */
    @Bean
    public Consumer<Long> listenCourseExpire() {
        return courseId -> {
            if (courseId == null) {
                log.error("接收到MQ消息有误，课程id为空（course.expire）");
                return;
            }
            log.debug("监听到课程{}完结", courseId);
            courseService.handleCourseDelete(courseId);
        };
    }
}
