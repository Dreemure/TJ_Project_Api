package com.tjxt.tjmicroservice.AutoConfiguration;

import com.tjxt.tjcommon.Security.CertificateRevocationChecker;
import com.tjxt.tjmicroservice.Config.CallerAuthorizationProperties;
import com.tjxt.tjmicroservice.Interceptor.RequestIdServerInterceptor;
import com.tjxt.tjmicroservice.Interceptor.ServiceIdentityServerInterceptor;
import com.tjxt.tjmicroservice.Interceptor.UserRelayClientInterceptor;
import com.tjxt.tjmicroservice.Interceptor.UserRelayServerInterceptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * 注册全局用户透传与 requestId 拦截器。
 * <p>客户端写 Metadata，服务端恢复上下文并在调用结束时清理。
 */
@AutoConfiguration(afterName =
        "com.tjxt.tjcommon.Autoconfigure.Security.MtlsSecurityAutoConfiguration")
@EnableConfigurationProperties(CallerAuthorizationProperties.class)
public class GrpcRelayAutoConfiguration {

    /**
     * 客户端透传拦截器：调用下游 gRPC 服务时携带当前登录用户。
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnClass(name = "org.springframework.grpc.client.GlobalClientInterceptor")
    public UserRelayClientInterceptor userRelayClientInterceptor() {
        return new UserRelayClientInterceptor();
    }

    /**
     * 服务端接收拦截器：把上游传来的用户信息放进 UserContext。
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnClass(name = "org.springframework.grpc.server.GlobalServerInterceptor")
    public UserRelayServerInterceptor userRelayServerInterceptor() {
        return new UserRelayServerInterceptor();
    }

    /**
     * 服务端链路拦截器：把上游传来的 requestId 放进 MDC（日志链路追踪）。
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnClass(name = "org.springframework.grpc.server.GlobalServerInterceptor")
    public RequestIdServerInterceptor requestIdServerInterceptor() {
        return new RequestIdServerInterceptor();
    }

    /**
     * 服务端调用方授权拦截器：读调用方证书的 CN，查"谁能调我"的允许列表。
     *
     * <p>这是 mTLS 的<b>授权</b>那一半 —— mTLS 只证明"对方是持合法证书的服务"，
     * 不证明"它有权调我"。少了这个拦截器，被攻破的任意合法服务都能调用其它所有服务。</p>
     *
     * <p>用 {@code @ConditionalOnProperty} 守卫：{@code tj.mtls.enabled} 未显式设为 true 时
     * <b>不注册这个 Bean</b>（零开销）。理由与网关签名开关一致 ——
     * 启用它要求所有调用方都已带证书，中间任何一个没配好，调用就会被拒。</p>
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnClass(name = "org.springframework.grpc.server.GlobalServerInterceptor")
    @ConditionalOnProperty(name = "tj.mtls.enabled", havingValue = "true")
    public ServiceIdentityServerInterceptor serviceIdentityServerInterceptor(
            CallerAuthorizationProperties callerAuthorizationProperties,
            CertificateRevocationChecker revocationChecker) {
        return new ServiceIdentityServerInterceptor(callerAuthorizationProperties, revocationChecker);
    }
}
