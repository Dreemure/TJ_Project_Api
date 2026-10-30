package com.tjxt.tjsearch.Grpc;

import com.tjxt.tjsearch.Service.ISearchService;
import com.tjxt.tjmicroservice.proto.QueryCoursesIdByNameRequest;
import com.tjxt.tjmicroservice.proto.QueryCoursesIdByNameResponse;
import com.tjxt.tjmicroservice.proto.SearchServiceGrpc;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 搜索服务 gRPC 服务端实现（{@code SearchService}，共 1 个 RPC）。
 *
 * <p><b>契约来源</b>：{@code tj-microservice-sdk/src/main/proto/SearchService.proto}
 * <pre>
 * rpc QueryCoursesIdByName (QueryCoursesIdByNameRequest{string keyword})
 *     returns (QueryCoursesIdByNameResponse{repeated int64 CoursesId});
 * </pre></p>
 *
 * <p><b>注册方式</b>（与 tj-user 的 {@code UserGrpcService} 一致）：继承生成类的
 * {@code SearchServiceImplBase}（它实现了 {@code BindableService}），加 Spring 的 {@code @Service}
 * 让组件扫描收进来即可 —— Spring gRPC 会把容器里所有 {@code BindableService} Bean 绑定到 gRPC 服务端，
 * 不需要额外注册代码。端口在 {@code docker/nacos/search-service.yaml} 的
 * {@code spring.grpc.server.port}（约定 = HTTP 端口 + 1000，默认 11021）。</p>
 *
 * <p><b>与客户端的分工</b>：{@code SearchGrpcClient}（SDK）负责 proto → 业务类型的转换与降级
 * （失败返回空列表），本类负责业务类型 → proto，<b>不做降级</b>：失败就返回 gRPC 错误码，
 * 由调用方决定怎么兜底。</p>
 *
 * <p><b>本类只做协议转换</b>：真正的 ES 查询（{@code match_phrase} 匹配课程名）在
 * {@link ISearchService#queryCoursesIdByName(String)} 里，这样 HTTP 入口
 * （{@code GET /v2/courses/name}）与 gRPC 入口共用同一套逻辑，不会跑出两套口径。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchGrpcService extends SearchServiceGrpc.SearchServiceImplBase {

    private final ISearchService searchService;

    /**
     * 根据关键字查询匹配的课程 id 列表（课程名短语匹配）。
     *
     * <p>proto3 的 {@code repeated int64} 不接受 null，所以对 Service 返回值做一次判空
     * （返回 null 时按"空集合"处理），避免只因为一个空值就返回 INTERNAL。</p>
     */
    @Override
    public void queryCoursesIdByName(QueryCoursesIdByNameRequest request,
                                     StreamObserver<QueryCoursesIdByNameResponse> responseObserver) {
        String keyword = request.getKeyword();
        try {
            List<Long> coursesId = searchService.queryCoursesIdByName(keyword);
            QueryCoursesIdByNameResponse.Builder builder = QueryCoursesIdByNameResponse.newBuilder();
            if (coursesId != null) {
                // 字段名 CoursesId → builder 方法 addAllCoursesId（protoc 的大小写规则）
                builder.addAllCoursesId(coursesId);
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryCoursesIdByName", keyword, e);
        }
    }

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     *
     * <p>为什么统一成 INTERNAL 而不是把 {@code CommonException}（ES 查询失败）映射成别的码：
     * 客户端 {@code SearchGrpcClient} 对任何 gRPC 异常都降级返回空列表，语义不会丢失，
     * 统一的错误码便于在网关/日志里区分"搜索服务故障"与"搜索无结果"。</p>
     *
     * @param bizKey 仅用于日志定位（这里是查询关键字）
     */
    private void onError(StreamObserver<?> responseObserver, String method, Object bizKey, Exception e) {
        log.error("gRPC 服务端处理失败：{}, bizKey={}", method, bizKey, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
