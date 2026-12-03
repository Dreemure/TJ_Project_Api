package com.tjxt.tjcourse.Config;

import io.grpc.ClientInterceptor;
import org.apache.seata.integration.grpc.interceptor.client.ClientTransactionInterceptor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GlobalClientInterceptor;

/**
 * 把 Seata XID 透传到题库服务。
 *
 * <p>课程上架由课程服务开启全局事务，题库写入通过 gRPC 完成。没有这个客户端拦截器，
 * 题库服务只能看到一次普通 gRPC 调用，无法注册为同一个 AT 分支。</p>
 */
@Configuration
@ConditionalOnProperty(name = "seata.enabled", havingValue = "true")
public class SeataGrpcClientConfiguration {

    /**
     * 注册向下游传播 Seata 事务上下文的 gRPC 客户端拦截器。
     *
     * @return 客户端拦截器
     */
    @Bean
    @GlobalClientInterceptor
    public ClientInterceptor seataTransactionClientInterceptor() {
        return new ClientTransactionInterceptor();
    }
}
