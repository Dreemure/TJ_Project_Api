package com.tjxt.tjpromotion.Config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 优惠促销服务的线程池配置。
 * <p>两个池子对应老项目 {@code PromotionConfig} 里的同名 Bean，业务代码用 {@code @Async("名字")}
 * 或构造注入 {@link Executor} 按名字取用：</p>
 * <ul>
 *   <li>{@code generateExchangeCodeExecutor}：生成兑换码（{@code @Async("generateExchangeCodeExecutor")}）——发券是低频动作，
 *       小池子 + CallerRunsPolicy，队列满了就在调用线程执行，绝不丢任务；</li>
 *   <li>{@code discountSolutionExecutor}：优惠方案排列组合的并行计算——单次结算会拆成几十个任务，
 *       用固定 12 线程 + 大队列；AbortPolicy 让"算不过来"显式暴露（老项目同款）。
 *       <b>注意</b>：注入时需要 {@code @Qualifier} 或按字段名匹配，容器里有两个 Executor Bean。</li>
 * </ul>
 * <p>{@code @EnableAsync} 由 tj-common 的 {@code VirtualThreadConfig} 全局开启，本服务无需重复标注。</p>
 */
@Slf4j
@Configuration
public class PromotionConfig {

    /**
     * 生成兑换码的线程池
     *
     * @return 执行器
     */
    @Bean
    public Executor generateExchangeCodeExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(5);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("exchange-code-handler-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }

    /**
     * 优惠方案计算的线程池
     *
     * @return 执行器
     */
    @Bean
    public Executor discountSolutionExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(12);
        executor.setMaxPoolSize(12);
        executor.setQueueCapacity(99999);
        executor.setThreadNamePrefix("discount-solution-calculator-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.initialize();
        return executor;
    }
}
