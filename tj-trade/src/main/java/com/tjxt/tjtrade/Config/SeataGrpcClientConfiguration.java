package com.tjxt.tjtrade.Config;

import io.grpc.ClientInterceptor;
import org.apache.seata.integration.grpc.interceptor.client.ClientTransactionInterceptor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.GlobalClientInterceptor;

/**
 * 把订单创建事务的 Seata XID 透传到促销服务。
 *
 * <p>订单写入和优惠券核销由一次同步 gRPC 调用串起。没有这个拦截器，
 * 促销服务会把核销当成本地事务提交，订单回滚时无法恢复券状态。</p>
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
