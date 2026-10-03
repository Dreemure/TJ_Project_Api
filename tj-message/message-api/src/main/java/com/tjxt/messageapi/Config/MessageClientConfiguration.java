package com.tjxt.messageapi.Config;

import com.tjxt.messageApi.proto.MessageServiceGrpc;
import com.tjxt.messageapi.Client.AsyncSmsClient;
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

    @Bean
    public AsyncSmsClient asyncSmsClient(StreamMqHelper mqHelper) {
        return new AsyncSmsClient(mqHelper);
    }
}