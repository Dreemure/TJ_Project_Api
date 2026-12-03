package com.tjxt.tjxeam.Config;

import io.grpc.ServerInterceptor;
import org.apache.seata.integration.grpc.interceptor.server.ServerTransactionInterceptor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;

/**
 * 接收课程服务传来的 Seata XID。
 *
 * <p>题库服务的题目关联写入必须加入课程上架的全局事务。这个服务端拦截器负责把 gRPC
 * Metadata 中的 XID 绑定到当前线程，让题库数据源代理能够注册 AT 分支并生成 undo_log。</p>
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
