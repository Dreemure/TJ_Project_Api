package com.tjxt.tjmicroservice.AutoConfiguration;

import com.tjxt.tjmicroservice.Interceptor.RequestIdServerInterceptor;
import com.tjxt.tjmicroservice.Interceptor.UserRelayClientInterceptor;
import com.tjxt.tjmicroservice.Interceptor.UserRelayServerInterceptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * 注册全局用户透传与 requestId 拦截器。
 * <p>客户端写 Metadata，服务端恢复上下文并在调用结束时清理。
 */
@AutoConfiguration
public class GrpcRelayAutoConfiguration {

    /**
     * 客户端透传拦截器：调用下游 gRPC 服务时携带当前登录用户。
     * @return 用户relay客户端拦截器
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnClass(name = "org.springframework.grpc.client.GlobalClientInterceptor")
    public UserRelayClientInterceptor userRelayClientInterceptor() {
        return new UserRelayClientInterceptor();
    }

    /**
     * 服务端接收拦截器：把上游传来的用户信息放进 UserContext。
     * @return 用户relayserver拦截器
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnClass(name = "org.springframework.grpc.server.GlobalServerInterceptor")
    public UserRelayServerInterceptor userRelayServerInterceptor() {
        return new UserRelayServerInterceptor();
    }

    /**
     * 服务端链路拦截器：把上游传来的 requestId 放进 MDC（日志链路追踪）。
     * @return 请求IDserver拦截器
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnClass(name = "org.springframework.grpc.server.GlobalServerInterceptor")
    public RequestIdServerInterceptor requestIdServerInterceptor() {
        return new RequestIdServerInterceptor();
    }
}
