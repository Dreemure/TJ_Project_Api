package com.tjxt.tjmicroservice.AutoConfiguration;

import com.tjxt.tjmicroservice.proto.AuthServiceGrpc;
import com.tjxt.tjmicroservice.proto.CourseServiceGrpc;
import com.tjxt.tjmicroservice.proto.ExamServiceGrpc;
import com.tjxt.tjmicroservice.proto.LearningServiceGrpc;
import com.tjxt.tjmicroservice.proto.PromotionServiceGrpc;
import com.tjxt.tjmicroservice.proto.RemarkServiceGrpc;
import com.tjxt.tjmicroservice.proto.SearchServiceGrpc;
import com.tjxt.tjmicroservice.proto.TradeServiceGrpc;
import com.tjxt.tjmicroservice.proto.UserServiceGrpc;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.client.ImportGrpcClients;

/**
 * gRPC 客户端（Stub）注册配置。
 * 职责：为每个下游服务显式声明"通道名"，把 Stub 绑定到对应通道。
 * 为什么不用包扫描：@ImportGrpcClients 的包扫描注册出来的 Stub 走的是**默认通道**
 * （spring.grpc.client.channel.default.target，默认 static://localhost:9090），
 * 无法为不同下游服务指定不同地址；显式写 target 才能把 Stub 绑定到
 * spring.grpc.client.channel.<target>.target 上（通道名 = 目标服务名）。
 * <p>
 * <b>Stub 类型统一为 {@code *BlockingV2Stub}</b>：这是 grpc-java 生成的新阻塞式 Stub，
 * 四种 RPC（unary / server-streaming / client-streaming / bidi）全都支持；
 * 老的 {@code *BlockingStub} 只支持 unary 与 server-streaming。
 * 本项目 9 个 proto 全部是 unary，两者的方法签名完全一致，因此业务代码（*GrpcClient）无需改动。
 * Spring gRPC 侧无需指定 {@code factory}：{@code BlockingV2StubFactory} 是预注册工厂，
 * 它的 {@code static supports(Class)} 会命中该类型，框架自动选用。
 * </p>
 * 说明：
 *   - 通道地址统一在 Nacos 的 shared-spring.yaml 中配置（spring.grpc.client.channel.*.target）
 *   - 各服务的 gRPC 服务端端口在各自 *-service.yaml 里配置（spring.grpc.server.port，约定 = HTTP 端口 + 1000）
 *   - 启动时会打印每个通道解析到的地址，缺配置会告警（见 GrpcChannelHealthLogger）
 */
@AutoConfiguration
public class GrpcClientRegistrationAutoConfiguration {

    /** 认证服务（角色、权限） */
    @Configuration
    @ImportGrpcClients(target = "auth-service", types = AuthServiceGrpc.AuthServiceBlockingV2Stub.class)
    static class AuthClientConfig {
    }

    /** 用户服务 */
    @Configuration
    @ImportGrpcClients(target = "user-service", types = UserServiceGrpc.UserServiceBlockingV2Stub.class)
    static class UserClientConfig {
    }

    /** 课程服务 */
    @Configuration
    @ImportGrpcClients(target = "course-service", types = CourseServiceGrpc.CourseServiceBlockingV2Stub.class)
    static class CourseClientConfig {
    }

    /** 学习服务 */
    @Configuration
    @ImportGrpcClients(target = "learning-service", types = LearningServiceGrpc.LearningServiceBlockingV2Stub.class)
    static class LearningClientConfig {
    }

    /** 考试服务 */
    @Configuration
    @ImportGrpcClients(target = "exam-service", types = ExamServiceGrpc.ExamServiceBlockingV2Stub.class)
    static class ExamClientConfig {
    }

    /** 促销服务 */
    @Configuration
    @ImportGrpcClients(target = "promotion-service", types = PromotionServiceGrpc.PromotionServiceBlockingV2Stub.class)
    static class PromotionClientConfig {
    }

    /** 备注（点赞/评价）服务 */
    @Configuration
    @ImportGrpcClients(target = "remark-service", types = RemarkServiceGrpc.RemarkServiceBlockingV2Stub.class)
    static class RemarkClientConfig {
    }

    /** 搜索服务 */
    @Configuration
    @ImportGrpcClients(target = "search-service", types = SearchServiceGrpc.SearchServiceBlockingV2Stub.class)
    static class SearchClientConfig {
    }

    /** 交易服务 */
    @Configuration
    @ImportGrpcClients(target = "trade-service", types = TradeServiceGrpc.TradeServiceBlockingV2Stub.class)
    static class TradeClientConfig {
    }
}
