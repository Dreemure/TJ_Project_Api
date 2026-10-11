package com.tjxt.tjremark.Grpc;

import com.tjxt.tjremark.Service.ILikedRecordService;
import com.tjxt.tjmicroservice.proto.GetLikedTimesRequest;
import com.tjxt.tjmicroservice.proto.GetLikedTimesResponse;
import com.tjxt.tjmicroservice.proto.IsBizLikedRequest;
import com.tjxt.tjmicroservice.proto.IsBizLikedResponse;
import com.tjxt.tjmicroservice.proto.LikedTimesItem;
import com.tjxt.tjmicroservice.proto.RemarkServiceGrpc;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 点赞服务 gRPC 服务端实现（RemarkService，2 个 RPC）。
 *
 * <p><b>契约</b>：{@code tj-microservice-sdk/src/main/proto/RemarkService.proto}
 * <ul>
 *   <li>{@code IsBizLiked(IsBizLikedRequest{bizIds, bizType}) → IsBizLikedResponse{likedBizIds}}
 *       —— "我点过哪些"，老项目 Feign 接口 {@code RemarkClient#isBizLiked} 的等价物；</li>
 *   <li>{@code GetLikedTimes(GetLikedTimesRequest{bizIds, bizType}) → GetLikedTimesResponse{items}}
 *       —— "某对象一共有多少人赞过"，读 Redis 的点赞集合
 *       {@code likes:set:biz:type:{bizType}:{bizId}} 的<b>基数</b>（{@code SCARD}）。</li>
 * </ul>
 * 客户端封装见 SDK 的 {@code RemarkGrpcClient}（它负责 proto → 业务 Set/Map 的转换与降级）。</p>
 *
 * <p><b>★ {@code bizType} 是必传字段（proto 字段号 2）</b>：点赞集合的 key
 * {@code likes:set:biz:type:{bizType}:{bizId}} 按业务类型隔离，没有类型就无法定位集合。
 * proto3 的 string 不能标 {@code required}，所以理论上仍可能收到空串（漏传、手写请求，
 * 或未发该字段的调用方）——
 * 本类把空串、纯空白统一归一成 null 再透传，由服务层判定为"缺参数"并<b>返回空结果 + warn 日志</b>
 * （见 {@code ILikedRecordService#isBizLiked}）。刻意<b>不提供</b>"不按类型过滤"的语义：
 * 那会把 QA 与 NOTE 的同号 id 混在一起判断，把别人的赞当成你的 —— 这正是原始 bug。
 * 返回空的代价只是"图标不亮"，比返回错数据小得多；也不抛异常，因为调用方只用来回显图标。</p>
 *
 * <p><b>兼容性</b>：proto 的字段号只能往后追加、不能重排（1 已被 bizIds 占用），因此新字段用 2。
 * 追加字段对老调用方是"不会报错"，但语义上<b>已经不存在</b>"不传类型 = 不过滤"这条老路：
 * 缺参数就是查不到，服务端不猜默认类型。</p>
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
     *
     * <p><b>bizType 缺失 = 查不到（返回空列表），不是"不过滤"</b>：服务端不做任何默认值猜测 ——
     * 猜错类型（比如把 QA 的赞当成 NOTE）比查不到更糟。缺参数时由
     * {@code ILikedRecordService#isBizLiked} 统一返回空集合并打一条 warn 日志，
     * 本类只负责把"空"归一化，不重复判断。
     */
    @Override
    public void isBizLiked(IsBizLikedRequest request,
                           StreamObserver<IsBizLikedResponse> responseObserver) {
        List<Long> bizIds = request.getBizIdsList();
        // 归一化：proto3 的 string 字段默认值是空串（漏传 / 手写请求拿到的就是 ""）。
        // 必须把空串、空白归一成 null 再下传，理由有两个：
        //   1) 让"缺业务类型"在 HTTP 与两个 RPC 三个入口上只有一种判断结果（服务层只判 null）；
        //   2) 若不归一，就会拼出 likes:set:biz:type::123 这种写入路径永远不会写的怪 key。
        // 归一后的 null 由服务层翻译成"返回空结果 + warn"（见 ILikedRecordService#isBizLiked），
        // 归一写法与 HTTP 入口 LikedRecordController#isBizLiked 完全一致。
        String bizType = request.getBizType();
        String type = (bizType == null || bizType.isBlank()) ? null : bizType.trim();
        try {
            // 空入参直接返回空响应：避免下游生成 IN () 这类无意义 SQL / 无谓的 Redis 往返
            if (bizIds.isEmpty()) {
                responseObserver.onNext(IsBizLikedResponse.getDefaultInstance());
                responseObserver.onCompleted();
                return;
            }
            // 按类型查：type 为 null（缺 bizType）时服务层返回空集合 + warn；
            // 不存在"不分类查"这条路径 —— 不分类会把不同类型的同号 id 混在一起判断。
            Set<Long> likedBizIds = likedRecordService.isBizLiked(bizIds, type);
            IsBizLikedResponse.Builder builder = IsBizLikedResponse.newBuilder();
            if (likedBizIds != null) {
                builder.addAllLikedBizIds(likedBizIds);
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError("isBizLiked", responseObserver, bizIds, type, e);
        }
    }

    /**
     * 批量查询业务对象的点赞数（总数）。
     *
     * <p><b>★ 数据来源：点赞集合的基数（{@code SCARD}）</b>，即
     * {@code likes:set:biz:type:{bizType}:{bizId}} 这个 Set(userId) 的元素个数 ——
     * 它是永久且权威的（点过赞的用户都在里面），所以这里是<b>当前真实点赞数</b>。
     * 特别地，它<b>不是</b>读 {@code likes:times:type:{bizType}} 那个 ZSet：
     * 那是 {@code readLikedTimesAndSendMessage} 用 {@code ZPOPMIN} 取走即删的"待通知增量队列"，
     * 已通知过的对象在那里必然查不到（详情见 {@code RedisConstants.LIKES_TIMES_KEY_PREFIX}）。
     * 因此本 RPC 的结果不受 {@code LikedTimesCheckJob} 是否在调度的影响。</p>
     *
     * <p><b>与 {@link #isBizLiked} 的三处相同、两处不同</b>：</p>
     * <ul>
     *   <li>相同：只做协议转换，业务逻辑下沉到 {@link ILikedRecordService}；
     *       身份的取用方式一致（本例其实用不到用户身份 —— 点赞数是"总数"，谁在查都一样，
     *       这是它与 IsBizLiked 的<b>本质区别</b>：后者返回的就是"当前用户"的点赞状态）；</li>
     *   <li>相同：bizType 的空串/空白归一成 null，写法与 {@link #isBizLiked} 和 HTTP 入口
     *       {@code LikedRecordController#isBizLiked} 完全一致，免得三个入口对"空"的理解出现分歧；</li>
     *   <li>相同：bizType 缺失（归一后为 null）时都<b>不猜默认类型</b>，而是返回空结果
     *       —— 两个 RPC 对"缺业务类型"的口径统一为"查不到"（这里返回空响应，
     *       {@link #isBizLiked} 返回空列表，服务层都会打 warn）；</li>
     *   <li>相同：失败时交给 {@link #onError} 转成 INTERNAL（降级是客户端的职责）；</li>
     *   <li>不同：空入参或空 bizType 直接返回<b>空响应</b>（不是报错）。空 bizType 的语义是
     *       "无法查询"而非"不过滤" —— 点赞数按类型分桶，没有类型就无从定位 key；</li>
     *   <li>不同：返回的是 {@code bizId ↔ 点赞数} 的<b>稀疏列表</b>，
     *       查不到的 bizId 不出现在 items 里，由客户端（{@code RemarkGrpcClient#getLikedTimes}）
     *       转成 Map、调用方按 0 兜底。</li>
     * </ul>
     */
    @Override
    public void getLikedTimes(GetLikedTimesRequest request,
                              StreamObserver<GetLikedTimesResponse> responseObserver) {
        List<Long> bizIds = request.getBizIdsList();
        // 归一化：proto3 的 string 默认值是空串（漏传 / 手写请求拿到的就是 ""），
        // 这里与 isBizLiked 用同一行写法把空串、纯空白统一成 null，避免拼出
        // likes:set:biz:type::123 这种少了一段类型的怪 key（写入路径永远不会写它，
        // 查出来会静默变成"点赞数全 0"）。
        String bizType = request.getBizType();
        String type = (bizType == null || bizType.isBlank()) ? null : bizType.trim();
        try {
            // 空入参直接返回空响应：没有可查的对象，没必要往下走一趟
            if (bizIds.isEmpty()) {
                responseObserver.onNext(GetLikedTimesResponse.getDefaultInstance());
                responseObserver.onCompleted();
                return;
            }
            // 缺 bizType 同样返回空响应（不是报错），并留一条 warn：
            // 本分支短路在协议层，不会进服务层，所以 warn 打在这里；
            // 服务层的同名 warn 覆盖其它入口（口径一致：缺业务类型 = 查不到，不猜默认类型）。
            if (type == null) {
                log.warn("GetLikedTimes 缺少 bizType（bizType 必传），返回空响应而不猜默认类型：bizIds={}", bizIds);
                responseObserver.onNext(GetLikedTimesResponse.getDefaultInstance());
                responseObserver.onCompleted();
                return;
            }
            Map<Long, Integer> likedTimesMap = likedRecordService.getLikedTimes(bizIds, type);
            GetLikedTimesResponse.Builder builder = GetLikedTimesResponse.newBuilder();
            if (likedTimesMap != null) {
                for (Map.Entry<Long, Integer> entry : likedTimesMap.entrySet()) {
                    // 服务层已保证不为 null，这里仍然防御一下：proto 的 setBizId/setLikedTimes
                    // 收到 null 会直接抛 NPE，而一个异常会让整批点赞数全丢
                    if (entry.getKey() == null || entry.getValue() == null) {
                        continue;
                    }
                    builder.addItems(LikedTimesItem.newBuilder()
                            .setBizId(entry.getKey())
                            .setLikedTimes(entry.getValue())
                            .build());
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError("getLikedTimes", responseObserver, bizIds, type, e);
        }
    }

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     *
     * <p>不做降级：降级是**客户端**（{@code RemarkGrpcClient}）的职责，
     * 服务端吞掉异常会让调用方无法区分"确实一个都没点赞"和"服务挂了"。</p>
     *
     * @param rpcName 出错的 RPC 名（本类有多个 RPC，日志里必须能区分是哪一个）
     * @param bizIds  仅用于日志定位
     * @param bizType 仅用于日志定位（已归一化，null 表示调用方没传/传了空）
     */
    private void onError(String rpcName, StreamObserver<?> responseObserver,
                         Object bizIds, String bizType, Exception e) {
        log.error("gRPC 服务端处理失败：{}, bizType={}, bizIds={}", rpcName, bizType, bizIds, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(rpcName + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
