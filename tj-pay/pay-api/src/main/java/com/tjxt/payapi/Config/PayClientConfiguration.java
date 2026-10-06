package com.tjxt.payapi.Config;

import com.tjxt.payapi.Client.PayGrpcClient;
import com.tjxt.payapi.proto.PayServiceGrpc;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.grpc.client.ImportGrpcClients;

/**
 * 支付 gRPC 客户端的自动装配。
 *
 * <p><b>为什么要显式写 target</b>：{@code @ImportGrpcClients} 如果走包扫描，
 * 注册出来的 Stub 会绑定到<b>默认通道</b>（spring.grpc.client.channel.default.target，
 * 默认 static://localhost:9090），无法指向 pay-service。显式声明
 * {@code target = "pay-service"}，框架才会去找
 * {@code spring.grpc.client.channel.pay-service.target} 这个配置项，
 * 把 Stub 绑到正确的地址上。（与 tj-microservice-sdk 的注册方式一致）</p>
 *
 * <p><b>为什么是 {@code BlockingV2Stub}</b>：V2 是 grpc-java 新的阻塞式 Stub，
 * 支持全部四种 RPC 形态；Spring gRPC 侧不需要指定 factory，
 * {@code BlockingV2StubFactory} 是预注册工厂，会自动命中该类型。</p>
 *
 * <p><b>为什么用 {@code @AutoConfiguration} + .imports 文件</b>：
 * pay-api 是"被别人依赖的 SDK 库"，不能在业务服务的主类上写组件扫描，
 * 只能靠自动配置注册。相比 {@code @Configuration}，{@code @AutoConfiguration}
 * 默认 proxyBeanMethods=false（轻量、启动快），且能参与自动配置排序——
 * 这是库模块的正确姿势（message-api 用的是普通 @Configuration，属于历史写法）。</p>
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
