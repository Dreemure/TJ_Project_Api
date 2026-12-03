package com.tjxt.tjtrade.Config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 退款请求专用线程池。
 * <p>移植自老项目 {@code com.tianji.trade.config.ThreadPoolConfig}：
 * 退款调用第三方支付是慢 IO，放在独立池里异步执行，避免拖住 HTTP/gRPC 线程。</p>
 *
 * <p>注意：本服务开启了虚拟线程（{@code spring.threads.virtual.enabled=true}），
 * Boot 的 {@code applicationTaskExecutor} 是 {@code SimpleAsyncTaskExecutor}，
 * 因此容器里 {@code ThreadPoolTaskExecutor} 类型的 Bean 只有下面这一个。</p>
 */
@Configuration
public class ThreadPoolConfig {

    /**
     * 退款请求异步执行器（Bean 名 sendRefundRequestExecutor，被 RefundApplyServiceImpl 按名注入）
     *
     * @return 线程pool任务执行器
     */
    @Bean
    public ThreadPoolTaskExecutor sendRefundRequestExecutor() {
        ThreadPoolTaskExecutor refundExecutor = new ThreadPoolTaskExecutor();
        // 配置核心线程数
        refundExecutor.setCorePoolSize(4);
        // 配置最大线程数
        refundExecutor.setMaxPoolSize(20);
        // 配置队列大小
        refundExecutor.setQueueCapacity(10000);
        // 配置线程池中的线程的名称前缀
        refundExecutor.setThreadNamePrefix("pd-user-async-service-");
        // 由调用者线程执行（队列满时不丢任务）
        refundExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        refundExecutor.initialize();
        return refundExecutor;
    }
}
