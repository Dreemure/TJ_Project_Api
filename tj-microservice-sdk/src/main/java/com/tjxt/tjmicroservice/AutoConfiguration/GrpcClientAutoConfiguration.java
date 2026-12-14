package com.tjxt.tjmicroservice.AutoConfiguration;

import com.tjxt.tjmicroservice.Client.AigcGrpcClient;
import com.tjxt.tjmicroservice.Client.AuthGrpcClient;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Client.ExamGrpcClient;
import com.tjxt.tjmicroservice.Client.LearningGrpcClient;
import com.tjxt.tjmicroservice.Client.PromotionGrpcClient;
import com.tjxt.tjmicroservice.Client.RemarkGrpcClient;
import com.tjxt.tjmicroservice.Client.SearchGrpcClient;
import com.tjxt.tjmicroservice.Client.TradeGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.grpc.client.autoconfigure.GrpcClientProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * gRPC 客户端包装类自动配置。
 * 职责：把 SDK 中的 9 个 gRPC 客户端包装类（*GrpcClient）注册为 Spring Bean。
 * 说明：
 *   - Stub（桩）由 @ImportGrpcClients 注册，见 GrpcClientRegistrationAutoConfiguration；
 *     本类在其之后加载（@AutoConfiguration(after = ...)），保证判断条件能看到 Stub Bean 定义
 *   - Stub 类型为 *BlockingV2Stub（原因见 GrpcClientRegistrationAutoConfiguration 的类注释）
 *   - 每个包装类都用 @ConditionalOnBean(对应 Stub) 守卫：业务服务只依赖部分服务（或未配置某个通道）时，
 *     不会因为缺少 Stub 而启动失败；需要时再补 spring.grpc.client.channels.* 配置即可
 *   - 使用 @ConditionalOnMissingBean：业务方可以自定义同类型 Bean 覆盖 SDK 的默认实现
 * 使用：注入对应客户端即可，例如
 *   <pre>private final UserGrpcClient userGrpcClient;</pre>
 */
@AutoConfiguration(after = GrpcClientRegistrationAutoConfiguration.class)
public class GrpcClientAutoConfiguration {

    /**
     * 启动后打印各 gRPC 通道解析到的地址；缺配置（仍指向默认 localhost:9090）时给出告警与修复指引。
     * @param context 传入的上下文
     * @param environment 用于读取 Spring 配置的环境
     * @param clientProperties 传入的客户端配置
     * @return gRPC渠道健康日志组件
     */
    @Bean
    @ConditionalOnClass(GrpcClientProperties.class)
    public GrpcChannelHealthLogger grpcChannelHealthLogger(ApplicationContext context,
                                                           Environment environment,
                                                           ObjectProvider<GrpcClientProperties> clientProperties) {
        return new GrpcChannelHealthLogger(context, environment, clientProperties);
    }

    /**
     * 认证服务客户端（角色、权限等）
     *
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return 认证gRPC客户端
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(AuthServiceGrpc.AuthServiceBlockingV2Stub.class)
    public AuthGrpcClient authGrpcClient(AuthServiceGrpc.AuthServiceBlockingV2Stub stub) {
        return new AuthGrpcClient(stub);
    }

    /**
     * 用户服务客户端
     *
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return 用户gRPC客户端
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(UserServiceGrpc.UserServiceBlockingV2Stub.class)
    public UserGrpcClient userGrpcClient(UserServiceGrpc.UserServiceBlockingV2Stub stub) {
        return new UserGrpcClient(stub);
    }

    /**
     * 课程服务客户端
     *
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return 课程gRPC客户端
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(CourseServiceGrpc.CourseServiceBlockingV2Stub.class)
    public CourseGrpcClient courseGrpcClient(CourseServiceGrpc.CourseServiceBlockingV2Stub stub) {
        return new CourseGrpcClient(stub);
    }

    /**
     * 学习服务客户端
     *
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return 学习gRPC客户端
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(LearningServiceGrpc.LearningServiceBlockingV2Stub.class)
    public LearningGrpcClient learningGrpcClient(LearningServiceGrpc.LearningServiceBlockingV2Stub stub) {
        return new LearningGrpcClient(stub);
    }

    /**
     * 考试服务客户端
     *
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return 题库gRPC客户端
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(ExamServiceGrpc.ExamServiceBlockingV2Stub.class)
    public ExamGrpcClient examGrpcClient(ExamServiceGrpc.ExamServiceBlockingV2Stub stub) {
        return new ExamGrpcClient(stub);
    }

    /**
     * 促销服务客户端
     *
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return 促销gRPC客户端
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(PromotionServiceGrpc.PromotionServiceBlockingV2Stub.class)
    public PromotionGrpcClient promotionGrpcClient(PromotionServiceGrpc.PromotionServiceBlockingV2Stub stub) {
        return new PromotionGrpcClient(stub);
    }

    /**
     * 备注（点赞/评价）服务客户端
     *
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return 点赞gRPC客户端
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(RemarkServiceGrpc.RemarkServiceBlockingV2Stub.class)
    public RemarkGrpcClient remarkGrpcClient(RemarkServiceGrpc.RemarkServiceBlockingV2Stub stub) {
        return new RemarkGrpcClient(stub);
    }

    /**
     * 搜索服务客户端。
     * <p>补注册：这类原先只在业务服务里被注入（tj-learning 的笔记/问答），但既没有注册 Stub，
     * 也没有对应的 gRPC 服务端实现，会直接导致注入失败。</p>
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return 搜索gRPC客户端
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(SearchServiceGrpc.SearchServiceBlockingV2Stub.class)
    public SearchGrpcClient searchGrpcClient(SearchServiceGrpc.SearchServiceBlockingV2Stub stub) {
        return new SearchGrpcClient(stub);
    }

    /**
     * 交易服务客户端
     *
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return 交易gRPC客户端
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(TradeServiceGrpc.TradeServiceBlockingV2Stub.class)
    public TradeGrpcClient tradeGrpcClient(TradeServiceGrpc.TradeServiceBlockingV2Stub stub) {
        return new TradeGrpcClient(stub);
    }

    /**
     * 学习助手（AIGC）服务客户端
     *
     * @param stub 服务调用桩，包含目标地址和调用设置
     * @return AIGC gRPC客户端
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(AigcServiceGrpc.AigcServiceBlockingV2Stub.class)
    public AigcGrpcClient aigcGrpcClient(AigcServiceGrpc.AigcServiceBlockingV2Stub stub) {
        return new AigcGrpcClient(stub);
    }
}
