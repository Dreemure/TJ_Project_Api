package com.tjxt.tjmicroservice.Client;

import com.tjxt.tjmicroservice.proto.GetLikedTimesRequest;
import com.tjxt.tjmicroservice.proto.IsBizLikedRequest;
import com.tjxt.tjmicroservice.proto.LikedTimesItem;
import com.tjxt.tjmicroservice.proto.RemarkServiceGrpc;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 点赞服务 gRPC 客户端封装。
 * 职责：通过 Spring Boot gRPC Starter 注入 Stub，调用 RemarkService，
 *       将 proto 响应转换为业务结构（{@code Set} / {@code Map}），并内聚降级逻辑
 *       （失败返回空 Set / 空 Map）。
 *
 * <p><b>{@code bizType} 是必传参数</b>：{@code IsBizLikedRequest} / {@code GetLikedTimesRequest} 的
 * {@code bizType} 直接决定 remark 侧读哪一个集合
 * （{@code likes:set:biz:type:{bizType}:{bizId}}），缺了它无法定位数据。
 * 因此本类对 null / 空白的 bizType 一律<b>直接返回空结果、不打 RPC、并记一条 warn</b>；
 * 服务端的口径完全相同（返回空结果 + warn），本地先拦一道只是省掉一次注定为空的往返。
 * 调用方请用 SDK 的 {@code LikeBizType} 常量传值
 * （tj-learning 的笔记 {@code NOTE} / 回答 {@code QA}）。</p>
 */
@Slf4j
@RequiredArgsConstructor
public class RemarkGrpcClient {

    /**
     * 自动注入 Stub。
     * 对应 application.yml 中 spring.grpc.client.channels.* 的通道配置。
     */
    private final RemarkServiceGrpc.RemarkServiceBlockingV2Stub stub;

    /**
     * 批量判断业务对象是否被当前用户点赞（<b>按业务类型过滤</b>）。
     * <p>调用失败时降级返回空 Set。
     *
     * @param bizIds  待判断的业务id列表
     * @param bizType 业务类型（{@code LikeBizType.QA} / {@code LikeBizType.NOTE}；
     *                调用方优先用 SDK 常量而不是裸字符串），<b>必传</b>
     * @return 已点赞的业务id集合；bizType 缺失或调用异常时返回空 Set
     */
    public Set<Long> isBizLiked(Iterable<Long> bizIds, String bizType) {
        // 缺 bizType 直接返回空 Set，不发 RPC：服务端同样把它判成"查不到"（返回空结果 + warn），
        // 这里先拦一道只是省掉一次注定为空的往返。语义与 getLikedTimes 的空值处理完全一致。
        // 为什么不"不分类查"：不分类会把 QA 与 NOTE 的同号 id 混在一起判断，
        // 把别人的赞当成当前用户的 —— 那正是要修掉的 bug，缺参数时宁可返回空。
        if (bizType == null || bizType.isBlank()) {
            log.warn("查询点赞状态缺少 bizType（bizType 必传），已返回空 Set 而不发 RPC：bizIds={}", bizIds);
            return Collections.emptySet();
        }
        try {
            var request = IsBizLikedRequest.newBuilder()
                    .addAllBizIds(toList(bizIds))
                    // proto3 的 string 不能为 null（builder 会抛 NPE）；走到这里 bizType 已保证非空白
                    .setBizType(bizType)
                    .build();
            var response = stub.isBizLiked(request);
            // proto 返回 List<Long>，业务需要 Set<Long>，转一下
            return new HashSet<>(response.getLikedBizIdsList());
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询点赞服务异常：isBizLiked, bizType={}, bizIds={}", bizType, bizIds, e);
            return Collections.emptySet();
        }
    }

    /**
     * 批量查询业务对象的点赞数（<b>总数</b>，与"谁点的赞"无关）。
     *
     * <p><b>为什么返回 {@code Map<Long, Integer>} 而不是 {@code List<LikedTimesDTO>}</b>：
     * 调用方的用法固定是"拿着一屏记录逐条填充 VO"，即按 bizId 取值 ——
     * Map 让这一步是 O(1)，且"缺失的键 = 查不到"与 proto 的契约（查不到的 bizId 不出现在结果里）
     * 天然对齐，调用方写 {@code map.getOrDefault(id, 0)} 就是兜底。
     * 若返回 List，每个调用方都要自己再转一次 Map（或写成 O(n²) 的 contains 查找），
     * 把这段转换放在客户端里只做一次。</p>
     *
     * <p><b>降级语义</b>：rpc 失败 / bizType 为空（记一条 warn）/ 入参为空 都返回空 Map，
     * 调用方按 0 兜底（与 {@code isBizLiked} 缺 bizType 或失败时返回空 Set 是同一套设计：
     * 点赞数显示 0 只是数字不准，抛异常会让整页列表查询失败）。</p>
     *
     * <p><b>★ 数据来源与时效性</b>：服务端返回的是 remark 侧<b>点赞集合</b>
     * {@code likes:set:biz:type:{bizType}:{bizId}} 的基数（{@code SCARD}），
     * 即"当前有多少人赞过"—— 精确的实时值，不受 remark 的
     * {@code LikedTimesCheckJob} / 定时通知链路影响。
     * 特别说明：它<b>不是</b>读 {@code likes:times:type:{bizType}} 那个 ZSet ——
     * 那个 ZSet 是定时任务用 {@code ZPOPMIN} 取走即删的"待通知增量队列"（不是点赞数存储），
     * 谁拿它当查询源，谁就会在定时任务真正被调度之后把点赞数整片显示成 0。</p>
     *
     * @param bizIds  待查询的业务id列表（如笔记id、回答/评论id）
     * @param bizType 业务类型（{@code LikeBizType.QA} / {@code LikeBizType.NOTE}），<b>必传</b>；
     *                为空时直接返回空 Map（点赞数按类型分桶，没有类型就无法查询，
     *                服务端对空类型也只会返回空结果，没必要白发一次 RPC）
     * @return bizId → 点赞数；查不到的 bizId 不在 Map 里；异常时返回空 Map
     */
    public Map<Long, Integer> getLikedTimes(Collection<Long> bizIds, String bizType) {
        // 空入参直接返回：没有可查的对象，结果必然为空，没必要发一次 RPC
        if (bizIds == null || bizIds.isEmpty()) {
            return Collections.emptyMap();
        }
        // 缺 bizType 直接返回空 Map 并发 warn：点赞数按类型分桶，缺类型是"无法查询"（不是"没有数据"），
        // 服务端对空类型同样只返回空结果（并打 warn）；这里提前返回省掉一次注定为空的 RPC，
        // 同时让"某个调用方漏传类型"在日志里看得见。
        if (bizType == null || bizType.isBlank()) {
            log.warn("查询点赞数缺少 bizType（bizType 必传），已返回空 Map 而不发 RPC：bizIds={}", bizIds);
            return Collections.emptyMap();
        }
        try {
            var request = GetLikedTimesRequest.newBuilder()
                    .addAllBizIds(toList(bizIds))
                    .setBizType(bizType)
                    .build();
            var response = stub.getLikedTimes(request);
            Map<Long, Integer> likedTimesMap = new HashMap<>(Math.max(1, response.getItemsCount()));
            for (LikedTimesItem item : response.getItemsList()) {
                // 服务端只返回查得到的项，这里原样收下即可（缺失的键由调用方按 0 兜底）
                likedTimesMap.put(item.getBizId(), item.getLikedTimes());
            }
            return likedTimesMap;
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询点赞服务异常：getLikedTimes, bizType={}, bizIds={}", bizType, bizIds, e);
            return Collections.emptyMap();
        }
    }

    // ==================== 工具方法 ====================

    /**
     * 将 Iterable<Long> 转为 List<Long>。
     * <p>若传入的是 List，直接返回；否则遍历收集。
     */
    private List<Long> toList(Iterable<Long> iterable) {
        if (iterable == null) {
            return List.of();
        }
        if (iterable instanceof List<Long> list) {
            return list;
        }
        var list = new java.util.ArrayList<Long>();
        for (var id : iterable) {
            list.add(id);
        }
        return list;
    }
}
