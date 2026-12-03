package com.tjxt.tjsearch.Service;

import java.util.List;

/**
 * 课程索引同步服务。
 *
 * <p>职责：把"课程上下架 / 订单支付退款"这两类业务事件转换成对 ES 索引 {@code course} 的写操作。
 * 老项目这些动作由 Feign 调用（{@code CourseClient}）+ MQ 监听触发，新项目分别换成
 * {@code CourseGrpcClient} 与 Spring Cloud Stream 函数式消费者，方法签名保持不变。</p>
 */
public interface ICourseService {

    /**
     * 课程下架/完结：直接从索引里删掉文档
     *
     * @param courseId 课程ID
     */
    void handleCourseDelete(Long courseId);

    /**
     * 课程上架：从课程服务拉取索引所需字段后写入索引
     *
     * @param courseId 课程ID
     */
    void handleCourseUp(Long courseId);

    /**
     * 订单支付/退款：批量调整课程的 sold（支付 +1，退款 -1）
     *
     * @param courseId 课程ID
     * @param amount 本次处理的金额
     */
    void updateCourseSold(List<Long> courseId, int amount);

    /**
     * 批量删除索引文档
     *
     * @param courseIds 课程ID集合
     */
    void handleCourseDeletes(List<Long> courseIds);
}
