package com.tjxt.tjpromotion.Config;

import io.grpc.ServerInterceptor;
import org.apache.seata.integration.grpc.interceptor.server.ServerTransactionInterceptor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;

/**
 * 接收交易服务传来的 Seata XID。
 *
 * <p>优惠券核销在促销库内执行本地 SQL。服务端拦截器把调用加入订单创建的
 * 全局事务，促销库的数据源代理才会记录 undo_log 并参与回滚。</p>
 */
@Configuration
@ConditionalOnProperty(name = "seata.enabled", havingValue = "true")
public class SeataGrpcServerConfiguration {

    /**
     * 注册接收 Seata 事务上下文的 gRPC 服务端拦截器。
     *
     * @return server拦截器
     */
    @Bean
    @GlobalServerInterceptor
    public ServerInterceptor seataTransactionServerInterceptor() {
        return new ServerTransactionInterceptor();
    }
}
