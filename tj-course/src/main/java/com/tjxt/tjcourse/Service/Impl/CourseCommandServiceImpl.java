package com.tjxt.tjcourse.Service.Impl;

import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcourse.Cache.CourseCacheInvalidator;
import com.tjxt.tjcourse.Service.CourseCommandService;
import com.tjxt.tjcourse.Service.CourseDraftCommandService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 课程写模型入口。
 *
 * <p>为什么单独一个类：此前 {@code CourseServiceImpl} 同时实现读、写两套接口，
 * "命令侧独立"实际上只是多挂了一个接口，事务边界仍在巨型服务里。
 * 现在写操作从这里进入，事务和副作用（缓存失效、MQ 事件）都在这一个类里可见。</p>
 *
 * <p>注意：这里**不**注入 {@code ICourseService}——它是兼容入口，
 * 反向注入会形成 Spring 循环依赖（草稿服务依赖 ICourseService）。</p>
 */
@Service
@Slf4j
public class CourseCommandServiceImpl implements CourseCommandService {

    private final CourseDraftCommandService courseDraftCommandService;
    private final CourseCacheInvalidator cacheInvalidator;
    private final StreamMqHelper mqHelper;

    /**
     * 初始化课程写入所需的依赖与配置。
     *
     * @param courseDraftCommandService 用于访问课程草稿写入service的依赖
     * @param cacheInvalidator 传入的缓存失效组件
     * @param mqHelper 用于访问流式消息helper的依赖
     */
    public CourseCommandServiceImpl(CourseDraftCommandService courseDraftCommandService,
                                    CourseCacheInvalidator cacheInvalidator,
                                    StreamMqHelper mqHelper) {
        this.courseDraftCommandService = courseDraftCommandService;
        this.cacheInvalidator = cacheInvalidator;
        this.mqHelper = mqHelper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, Integer version) {
        // 1. 版本校验 + 删除草稿
        courseDraftCommandService.advanceVersion(id, version);
        courseDraftCommandService.delete(id);
        // 2. 失效课程与分类聚合缓存（提交后生效）
        cacheInvalidator.invalidateCourse(id);
        // 3. 发删除事件，下游（搜索/学习等）各自处理
        mqHelper.send(MqConstants.Binding.COURSE_DELETE_OUT, id);
    }
}
