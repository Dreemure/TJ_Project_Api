package com.tjxt.tjcommon.Autoconfigure.VirtualThread;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * 提供虚拟线程执行器及 @Async 上下文装饰器，传递 MDC 和用户信息。
 * <p>自行创建线程或执行器时，需使用 ThreadContextSnapshot 显式包装任务。
 */
@EnableAsync
@Configuration
@Slf4j
public class VirtualThreadConfig {

    /** @Async 执行器的 Bean 名（与 Boot 的约定一致） */
    private static final String APPLICATION_TASK_EXECUTOR = "applicationTaskExecutor";

    /** @Async 的兜底查找名（类型查找不唯一时 Spring 按这个名字找） */
    private static final String DEFAULT_TASK_EXECUTOR = "taskExecutor";

    /**
     * 虚拟线程执行器（固定 Bean 名称，便于 @Qualifier 注入；已内建线程上下文传递）
     *
     * @return 执行器
     */
    @Bean
    public Executor virtualThreadExecutor() {
        log.info("已启用虚拟线程执行器 virtualThreadExecutor（含线程上下文传递）");
        return new ThreadContextExecutor(Executors.newVirtualThreadPerTaskExecutor());
    }

    /**
     * 线程上下文传递装饰器。
     * <p>Boot 的执行器构建器会自动收集容器中的 TaskDecorator Bean 并应用，
     * 所以这个 Bean 就是 @Async 能拿到 requestId / UserContext 的关键。
     * @return 任务decorator
     */
    @Bean
    public TaskDecorator threadContextTaskDecorator() {
        return new ThreadContextTaskDecorator();
    }

    /**
     * @Async 执行器兜底：只有在容器里没有 applicationTaskExecutor 时才注册，避免与 Boot 的同名 Bean 冲突。
     * <p>正常情况（Boot 的自动配置先生效）下本 Bean 不会创建，@Async 用的是 Boot 的执行器 + 本类的装饰器。
     * @param threadContextTaskDecorator 传入的线程上下文任务decorator
     * @return 异步任务执行器
     */
    @Bean(name = {APPLICATION_TASK_EXECUTOR, DEFAULT_TASK_EXECUTOR})
    @ConditionalOnMissingBean(name = APPLICATION_TASK_EXECUTOR)
    public AsyncTaskExecutor tjFallbackApplicationTaskExecutor(TaskDecorator threadContextTaskDecorator) {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor();
        executor.setThreadNamePrefix("tj-async-");
        executor.setVirtualThreads(true);                      // 每个任务一个虚拟线程
        executor.setTaskDecorator(threadContextTaskDecorator); // 搬运线程上下文
        log.info("未发现 applicationTaskExecutor，已由 tj-common 兜底提供（虚拟线程 + 线程上下文传递）");
        return executor;
    }

    /**
     * 兼容老项目"按名字注入 {@code taskExecutor}"的写法。
     *
     * <p>背景（实测踩过）：本类注册的 {@code virtualThreadExecutor} 是 {@code Executor} 类型，
     * 而 Boot 的 {@code applicationTaskExecutor} 带 {@code @ConditionalOnMissingBean(Executor.class)}，
     * 于是 Boot 不再提供它 —— 连带它同时声明的 {@code taskExecutor} 别名也一并消失。
     * 老项目代码里存在 {@code @Resource(name = "taskExecutor")} 的注入点
     * （例如课程服务的 {@code CategoryServiceImpl}），结果服务启动即失败：
     * <pre>required a bean named 'taskExecutor' that could not be found</pre>
     *
     * <p>所以这里显式补一个名为 {@code taskExecutor} 的 Bean（同样带线程上下文传递），
     * 让按名字注入 {@code taskExecutor} 的老写法继续可用；且带
     * {@code @ConditionalOnMissingBean}，若将来 Boot 又提供了同名 Bean 也不会冲突。
     * @return 执行器
     */
    @Bean(name = DEFAULT_TASK_EXECUTOR)
    @ConditionalOnMissingBean(name = DEFAULT_TASK_EXECUTOR)
    public Executor tjTaskExecutor() {
        log.info("已注册 taskExecutor 别名（指向 virtualThreadExecutor，兼容老项目按名字注入）");
        return virtualThreadExecutor();
    }
}
