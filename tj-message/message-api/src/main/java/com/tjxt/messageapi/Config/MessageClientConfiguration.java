package com.tjxt.messageapi.Config;

import com.tjxt.messageapi.proto.MessageServiceGrpc;
import com.tjxt.messageapi.Client.AsyncSmsClient;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.messageapi.Client.SyncSmsClient;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.grpc.client.ImportGrpcClients;

import java.util.concurrent.Executor;

/**
 * 装配同步和异步短信客户端。
 */
@Configuration
@ImportGrpcClients(
        target = "message-service",
        types = MessageServiceGrpc.MessageServiceBlockingV2Stub.class
)
public class MessageClientConfiguration {

    /**
     * 向 Spring 容器提供同步短信客户端。
     *
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return 同步短信客户端
     */
    @Bean
    public SyncSmsClient syncSmsClient(MessageServiceGrpc.MessageServiceBlockingV2Stub stub) {
        return new SyncSmsClient(stub);
    }

    /**
     * 站内通知写入客户端（事件驱动型通知：别的服务在业务事件发生时给某个用户写一条消息）。
     *
     * <p>与 {@link SyncSmsClient} 共用同一个 Stub 通道（{@code message-service}），
     * 不额外声明通道 —— 两个 RPC 属于同一个服务，分两个通道只会多一份连接与配置。</p>
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return 消息gRPC客户端
     */
    @Bean
    public MessageGrpcClient messageGrpcClient(
            MessageServiceGrpc.MessageServiceBlockingV2Stub stub,
            @Qualifier("virtualThreadExecutor") ObjectProvider<Executor> virtualThreadExecutor) {
        return new MessageGrpcClient(stub, virtualThreadExecutor.getIfAvailable(() -> Runnable::run));
    }

    /**
     * 向 Spring 容器提供异步短信客户端。
     *
     * @param mqHelper 用于访问流式消息helper的依赖
     * @return 异步短信客户端
     */
    @Bean
    public AsyncSmsClient asyncSmsClient(StreamMqHelper mqHelper) {
        return new AsyncSmsClient(mqHelper);
    }
}