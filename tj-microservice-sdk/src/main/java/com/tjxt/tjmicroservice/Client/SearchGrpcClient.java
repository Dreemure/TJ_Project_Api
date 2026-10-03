package com.tjxt.tjmicroservice.Client;

import com.tjxt.tjmicroservice.proto.QueryCoursesIdByNameRequest;
import com.tjxt.tjmicroservice.proto.QueryCoursesIdByNameResponse;
import com.tjxt.tjmicroservice.proto.SearchServiceGrpc;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;

/**
 * 搜索服务 gRPC 客户端封装。
 * <p>职责：通过 Stub 调用 SearchService，内聚降级逻辑（失败返回默认值）。
 */
@Slf4j
@RequiredArgsConstructor
public class SearchGrpcClient {

    // Stub：gRPC 生成的客户端代理对象
    private final SearchServiceGrpc.SearchServiceBlockingV2Stub stub;

    // ==================== 业务方法 ====================

    /**
     * 根据关键字查询匹配的课程 id 列表。
     * <p>调用失败、关键字为空时降级返回空列表。
     *
     * @param keyword 搜索关键字
     * @return 匹配的课程 id 列表；异常或空关键字时返回空列表
     */
    public List<Long> queryCoursesIdByName(String keyword) {
        // 前置校验：关键字为空直接返回，避免无意义的远程调用
        if (!StringUtils.hasText(keyword)) {
            return Collections.emptyList();
        }
        try {
            var request = QueryCoursesIdByNameRequest.newBuilder()
                    .setKeyword(keyword)
                    .build();
            QueryCoursesIdByNameResponse response = stub.queryCoursesIdByName(request);
            return response.getCoursesIdList();
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询搜索服务异常：queryCoursesIdByName, keyword={}", keyword, e);
            return Collections.emptyList();
        }
    }
}