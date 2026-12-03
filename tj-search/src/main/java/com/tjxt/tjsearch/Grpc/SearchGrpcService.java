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

/** 搜索 gRPC 接口，复用业务层并转换协议对象。 */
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
     * @param request 查询课程IDby名称的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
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
