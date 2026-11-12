package com.tjxt.payapi.Config;

import com.tjxt.payapi.Client.PayGrpcClient;
import com.tjxt.payapi.proto.PayServiceGrpc;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.grpc.client.ImportGrpcClients;

/**
 * 将支付 Stub 显式绑定到 pay-service 通道，避免退回默认 localhost:9090。
 */
@AutoConfiguration
@ImportGrpcClients(
        target = "pay-service",
        types = PayServiceGrpc.PayServiceBlockingV2Stub.class
)
public class PayClientConfiguration {

    /**
     * 暴露业务视角的支付客户端。
     *
     * <p>Stub 由上面的 {@code @ImportGrpcClients} 注册为 Bean，这里只是把它包一层，
     * 让业务代码永远面向 pay-domain 的 DTO，而不是 proto 生成类——
     * 这样以后换协议（例如换回 HTTP/OpenFeign）只改本模块，业务侧零改动。</p>
     *
     * @param stub 支付服务的阻塞式 V2 Stub
     * @return 支付 gRPC 客户端
     */
    @Bean
    public PayGrpcClient payGrpcClient(PayServiceGrpc.PayServiceBlockingV2Stub stub) {
        return new PayGrpcClient(stub);
    }
}
