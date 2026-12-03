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

/** 点赞 gRPC 接口，复用业务层并转换协议对象。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RemarkGrpcService extends RemarkServiceGrpc.RemarkServiceImplBase {

    private final ILikedRecordService likedRecordService;

    /**
     * 查询当前用户在指定业务类型下已点赞的 ID。
     * <p>用户身份由 gRPC 上下文传递，空类型或空入参返回空集合。
     * @param request is业务liked的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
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
     * 通过点赞 Set 的 SCARD 批量查询实时计数，不读取通知 ZSet。
     * <p>未命中的 ID 可从结果中省略，调用方按 0 处理。
     * @param request getliked次数的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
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
