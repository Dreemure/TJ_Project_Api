package com.tjxt.tjremark.Grpc;

import com.tjxt.tjremark.Service.ILikedRecordService;
import com.tjxt.tjmicroservice.proto.IsBizLikedRequest;
import com.tjxt.tjmicroservice.proto.IsBizLikedResponse;
import com.tjxt.tjmicroservice.proto.RemarkServiceGrpc;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * 点赞服务 gRPC 服务端实现（RemarkService，仅 1 个 RPC）。
 *
 * <p><b>契约</b>：{@code tj-microservice-sdk/src/main/proto/RemarkService.proto}
 * —— {@code IsBizLiked(IsBizLikedRequest{bizIds}) → IsBizLikedResponse{likedBizIds}}。
 * 它是老项目 Feign 接口 {@code RemarkClient#isBizLiked} 的等价物，
 * 客户端封装见 SDK 的 {@code RemarkGrpcClient}（它负责 proto → 业务 Set 的转换与降级）。</p>
 *
 * <p><b>注册方式</b>：继承生成类的 {@code RemarkServiceImplBase}（实现了 {@code BindableService}），
 * 加 Spring 的 {@code @Service} 让组件扫描收进来即可 —— Spring gRPC 会把容器里所有
 * {@code BindableService} Bean 绑定到 gRPC 服务端，不需要额外注册代码。
 * 端口在 {@code remark-service.yaml} 的 {@code spring.grpc.server.port}（约定 = HTTP 端口 + 1000，即 11022）。</p>
 *
 * <p><b>本类只做协议转换</b>：业务逻辑一律下沉到 {@link ILikedRecordService}，
 * 这样 HTTP（{@code /v2/likes/list}）与 gRPC 两个入口共用同一套逻辑，不会跑出两套口径。
 * 与 tj-user 的 {@code UserGrpcService} 保持同一结构。</p>
 *
 * @author 虎哥
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RemarkGrpcService extends RemarkServiceGrpc.RemarkServiceImplBase {

    private final ILikedRecordService likedRecordService;

    /**
     * 批量判断业务对象是否被当前用户点赞。
     *
     * <p><b>★ 用户身份从 gRPC 上下文取，不从请求体传</b>。链路如下（已逐层核实）：</p>
     * <ol>
     *   <li>调用方（如 tj-learning 的 {@code InteractionReplyServiceImpl}）在业务线程里
     *       {@code UserContext.getUser()} 有值 —— 那是 {@code UserContextFilter} 从网关的
     *       {@code user-info} 头解析出来的；</li>
     *   <li>SDK 的 {@code UserRelayClientInterceptor}（{@code @GlobalClientInterceptor}）把该用户
     *       以明文 JSON 写进 gRPC Metadata 的 {@code user-info}；</li>
     *   <li>本服务侧，SDK 的 {@code UserRelayServerInterceptor}（{@code @GlobalServerInterceptor}，
     *       Bean 由 {@code GrpcRelayAutoConfiguration} 注册，有
     *       {@code @ConditionalOnClass(org.springframework.grpc.server.GlobalServerInterceptor)}
     *       守卫 —— 本服务通过 tj-microservice-sdk 引了 spring-boot-starter-grpc-server，条件成立）
     *       在 {@code onHalfClose} 等**业务回调**里解析 Metadata 并**同时**写入两个 ThreadLocal：
     *       {@code com.tjxt.tjmicroservice.Context.UserContext}（LoginUserDTO）与
     *       {@code com.tjxt.tjcommon.Utils.UserContext}（Long userId）；</li>
     *   <li>所以本类走 {@code ILikedRecordService#isBizLiked}，内部读的是
     *       <b>tj-common 的 {@code UserContext.getUser()}</b>，在 gRPC 服务端能取到值。</li>
     * </ol>
     * <p><b>为什么项目里有两个 UserContext 却不会踩坑</b>：两个是彼此独立的 ThreadLocal，
     * 服务端拦截器是"两个都写"（关键的那行注释就写在
     * {@code UserRelayServerInterceptor#withUser} 里），HTTP 侧的 {@code UserContextFilter} 同样两个都写。
     * 也就是说 tj-common 的那个是**两条链路的公共出口**，业务代码统一读它就够了；
     * 只要不在业务里手工 {@code set} 其中一个而忘了另一个，就不会出现"HTTP 有值、gRPC 没值"。
     * （历史上 SDK 的拦截器只在 {@code interceptCall} 里 set，会被 grpc-java 的线程跳转丢掉，
     * 现已改为每个回调入口重新 set。）</p>
     *
     * <p><b>取不到用户时返回空列表，而不是抛错</b>：由
     * {@code LikedRecordServiceRedisImpl#isBizLiked} 兜底（userId 为 null 直接返回空集合）。
     * 客户端 {@code RemarkGrpcClient} 对任何 gRPC 异常都会降级为空 Set，所以这里抛错虽然也不会
     * 让调用方崩，但会在日志里留下大量噪声（未登录浏览列表是很正常的场景）。</p>
     */
    @Override
    public void isBizLiked(IsBizLikedRequest request,
                           StreamObserver<IsBizLikedResponse> responseObserver) {
        List<Long> bizIds = request.getBizIdsList();
        try {
            // 空入参直接返回空响应：避免下游生成 IN () 这类无意义 SQL / 无谓的 Redis 往返
            if (bizIds.isEmpty()) {
                responseObserver.onNext(IsBizLikedResponse.getDefaultInstance());
                responseObserver.onCompleted();
                return;
            }
            Set<Long> likedBizIds = likedRecordService.isBizLiked(bizIds);
            IsBizLikedResponse.Builder builder = IsBizLikedResponse.newBuilder();
            if (likedBizIds != null) {
                builder.addAllLikedBizIds(likedBizIds);
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, bizIds, e);
        }
    }

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     *
     * <p>不做降级：降级是**客户端**（{@code RemarkGrpcClient}）的职责，
     * 服务端吞掉异常会让调用方无法区分"确实一个都没点赞"和"服务挂了"。</p>
     *
     * @param bizIds 仅用于日志定位
     */
    private void onError(StreamObserver<?> responseObserver, Object bizIds, Exception e) {
        log.error("gRPC 服务端处理失败：isBizLiked, bizIds={}", bizIds, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription("isBizLiked 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
