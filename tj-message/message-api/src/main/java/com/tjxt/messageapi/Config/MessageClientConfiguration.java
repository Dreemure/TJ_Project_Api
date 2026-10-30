package com.tjxt.messageapi.Config;

import com.tjxt.messageapi.proto.MessageServiceGrpc;
import com.tjxt.messageapi.Client.AsyncSmsClient;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.messageapi.Client.SyncSmsClient;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.grpc.client.ImportGrpcClients;

@Configuration
@ImportGrpcClients(
        target = "message-service",
        types = MessageServiceGrpc.MessageServiceBlockingV2Stub.class
)
public class MessageClientConfiguration {

    @Bean
    public SyncSmsClient syncSmsClient(MessageServiceGrpc.MessageServiceBlockingV2Stub stub) {
        return new SyncSmsClient(stub);
    }

    /**
     * 站内通知写入客户端（事件驱动型通知：别的服务在业务事件发生时给某个用户写一条消息）。
     *
     * <p>与 {@link SyncSmsClient} 共用同一个 Stub 通道（{@code message-service}），
     * 不额外声明通道 —— 两个 RPC 属于同一个服务，分两个通道只会多一份连接与配置。</p>
     */
    @Bean
    public MessageGrpcClient messageGrpcClient(MessageServiceGrpc.MessageServiceBlockingV2Stub stub) {
        return new MessageGrpcClient(stub);
    }

    @Bean
    public AsyncSmsClient asyncSmsClient(StreamMqHelper mqHelper) {
        return new AsyncSmsClient(mqHelper);
    }
}