package com.tjxt.tjmicroservice.AutoConfiguration;

import com.tjxt.tjmicroservice.proto.AigcServiceGrpc;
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
 * 显式绑定 gRPC Stub 与下游通道，避免所有客户端误连默认地址。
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

    /** 学习助手（AIGC）服务 */
    @Configuration
    @ImportGrpcClients(target = "aigc-service", types = AigcServiceGrpc.AigcServiceBlockingV2Stub.class)
    static class AigcClientConfig {
    }
}
