package com.tjxt.tjsearch.Mq;

import com.tjxt.tjsearch.Service.ICourseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Consumer;

/**
 * 课程事件消费者（纯 Spring Cloud Stream 函数式，不再使用 Spring AMQP 的 {@code @RabbitListener}）。
 *
 * <p><b>与老项目的对应关系</b>：老 {@code CourseEventListener} 用
 * {@code @RabbitListener(bindings = @QueueBinding(...))} 监听
 * {@code course.topic} 的 {@code course.up/down/expire} 三个 routingKey；
 * 新项目改成 {@code @Bean Consumer<Long>}，输入绑定名遵循 SCSt 约定 {@code <函数名>-in-0}：</p>
 * <ul>
 *     <li>{@code listenCourseUp-in-0} → {@code course.topic} / {@code course.up}（生产者：tj-course 的 CourseDraftServiceImpl）</li>
 *     <li>{@code listenCourseDown-in-0} → {@code course.topic} / {@code course.down}</li>
 *     <li>{@code listenCourseExpire-in-0} → {@code course.topic} / {@code course.expire}（生产者：tj-course 的 CourseServiceImpl）</li>
 * </ul>
 *
 * <p><b>为什么必须同步改配置</b>：destination / group / binding-routing-key 都在
 * {@code docker/nacos/search-service.yaml}；绑定名跟着方法名走，改方法名要同时改
 * {@code spring.cloud.function.definition}、{@code spring.cloud.stream.bindings} 与
 * {@code spring.cloud.stream.rabbit.bindings} 三处，否则消息会被静默丢弃（详见 {@code docs/mq.md} 规则 1/3/5）。</p>
 *
 * <p><b>载荷为什么是 {@code Long}</b>：生产者 {@code mqHelper.send(COURSE_UP_OUT, id)} 发出去的就是课程id
 * （标量），与 tj-learning 的 {@code Consumer<Long>} 消费者同一套编解码（fastjson2）。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class CourseEventListener {

    private final ICourseService courseService;

    /**
     * 课程上架：把课程写入 ES 索引。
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
     * 课程完结：与下架同样处理（老代码就是复用 handleCourseDelete）。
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
