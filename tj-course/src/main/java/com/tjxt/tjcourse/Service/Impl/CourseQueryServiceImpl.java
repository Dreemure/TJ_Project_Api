package com.tjxt.tjcourse.Service.Impl;

import com.alibaba.fastjson2.TypeReference;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.AsyncTasks;
import com.tjxt.tjcourse.Constants.CourseStatus;
import com.tjxt.tjcourse.Mapper.CourseQueryMapper;
import com.tjxt.tjcourse.Model.Dto.CoursePageQuery;
import com.tjxt.tjcourse.Model.Query.CoursePageRow;
import com.tjxt.tjcourse.Model.Vo.CoursePageVO;
import com.tjxt.tjcourse.Model.Vo.CourseStatsVO;
import com.tjxt.tjcourse.Model.Vo.NameExistVO;
import com.tjxt.tjcourse.Service.CourseDraftQueryService;
import com.tjxt.tjcourse.Service.CourseQueryService;
import com.tjxt.tjmicroservice.Client.TradeGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 课程读模型服务。
 *
 * <p>查询 SQL 和 DTO 映射集中在 QueryMapper，服务只负责选择读表和补充跨服务只读数据。</p>
 *
 * <p>跨服务补充数据（更新人姓名、报名人数）的两个约束：</p>
 * <ul>
 *   <li><b>降级</b>：user / trade 不可用时，列表照常返回，只是少两个附加字段——
 *       不能让分页接口的可用性依赖另外两个服务；</li>
 *   <li><b>短 TTL 缓存</b>：按「本页涉及的 id 集合」缓存补充结果，减少跨服务调用。
 *       缓存本身失败也直接回源，不把 Redis 的错误放大成读接口的错误。</li>
 * </ul>
 */
@Slf4j
@Service
public class CourseQueryServiceImpl implements CourseQueryService {

    /** 更新人姓名：变化不频繁，60 秒足够同时兼顾新鲜度与跨服务调用量。 */
    private static final Duration UPDATER_NAME_TTL = Duration.ofSeconds(60);
    /** 报名人数：变化相对频繁，30 秒。 */
    private static final Duration SOLD_COUNT_TTL = Duration.ofSeconds(30);
    /** 空/降级结果的缓存时间要短，避免一次故障被缓存成"长时间没数据"。 */
    private static final Duration DEGRADED_TTL = Duration.ofSeconds(5);

    private final CourseQueryMapper queryMapper;
    private final UserGrpcClient userClient;
    private final TradeGrpcClient tradeClient;
    private final CourseDraftQueryService draftQueryService;
    private final RedisCacheHelper cacheHelper;
    private final Executor virtualThreadExecutor;

    /**
     * 初始化课程查询所需的依赖与配置。
     *
     * @param queryMapper           用于访问课程查询mapper的依赖
     * @param userClient            用于访问用户gRPC的依赖
     * @param tradeClient           用于访问交易gRPC的依赖
     * @param draftQueryService     用于访问课程草稿查询service的依赖
     * @param cacheHelper           用于访问Redis缓存helper的依赖
     * @param virtualThreadExecutor 用于分页跨服务并行扇出的虚拟线程执行器
     */
    public CourseQueryServiceImpl(CourseQueryMapper queryMapper,
                                  UserGrpcClient userClient,
                                  TradeGrpcClient tradeClient,
                                  CourseDraftQueryService draftQueryService,
                                  RedisCacheHelper cacheHelper,
                                  @Qualifier("virtualThreadExecutor") Executor virtualThreadExecutor) {
        this.queryMapper = queryMapper;
        this.userClient = userClient;
        this.tradeClient = tradeClient;
        this.draftQueryService = draftQueryService;
        this.cacheHelper = cacheHelper;
        this.virtualThreadExecutor = virtualThreadExecutor;
    }

    @Override
    @Transactional(readOnly = true)
    public PageDTO<CoursePageVO> queryPage(CoursePageQuery query) {
        boolean draft = CourseStatus.NO_UP_SHELF.getStatus().equals(query.getStatus())
                || CourseStatus.DOWN_SHELF.getStatus().equals(query.getStatus());
        Page<CoursePageRow> page = query.toMpPage();
        page = draft
                ? queryMapper.selectDraftPage(page, query)
                : queryMapper.selectPublishedPage(page, query);

        if (page.getRecords() == null || page.getRecords().isEmpty()) {
            return PageDTO.empty(page);
        }

        List<Long> updaterIds = page.getRecords().stream()
                .map(CoursePageRow::getUpdater)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        List<Long> courseIds = page.getRecords().stream()
                .map(CoursePageRow::getId)
                .filter(Objects::nonNull)
                .toList();

        // 并行扇出两路跨服务补充（更新人姓名 + 报名人数），各自内部带缓存与降级
        CompletableFuture<Map<Long, String>> updaterNamesFuture = updaterIds.isEmpty()
                ? CompletableFuture.completedFuture(Collections.emptyMap())
                : AsyncTasks.supplyAsync(() -> loadUpdaterNames(updaterIds), virtualThreadExecutor);
        CompletableFuture<Map<Long, Integer>> soldFuture = courseIds.isEmpty()
                ? CompletableFuture.completedFuture(Collections.emptyMap())
                : AsyncTasks.supplyAsync(() -> loadEnrollCounts(courseIds), virtualThreadExecutor);

        AsyncTasks.awaitAll(updaterNamesFuture, soldFuture);
        Map<Long, String> loadedUpdaterNames = AsyncTasks.await(updaterNamesFuture);
        Map<Long, String> updaterNames = loadedUpdaterNames != null ? loadedUpdaterNames : Collections.emptyMap();
        Map<Long, Integer> loadedSold = AsyncTasks.await(soldFuture);
        Map<Long, Integer> sold = loadedSold != null ? loadedSold : Collections.emptyMap();

        Function<CoursePageRow, CoursePageVO> mapper = row -> {
            CoursePageVO vo = new CoursePageVO();
            vo.setId(row.getId());
            vo.setVersion(row.getVersion());
            vo.setName(row.getName());
            vo.setPrice(row.getPrice());
            vo.setCoverUrl(row.getCoverUrl());
            vo.setCategories(row.getCategories());
            vo.setSections(row.getSections());
            vo.setSold(sold.getOrDefault(row.getId(), 0));
            vo.setScore(row.getScore());
            vo.setStatus(row.getStatus());
            vo.setUpdaterName(updaterNames.get(row.getUpdater()));
            vo.setUpdateTime(row.getUpdateTime());
            vo.setStep(row.getStep());
            vo.setPublishTime(row.getPublishTime());
            vo.setPurchaseEndTime(row.getPurchaseEndTime());
            return vo;
        };
        return PageDTO.of(page, mapper);
    }

    @Override
    @Transactional(readOnly = true)
    public NameExistVO checkName(String name, Long id) {
        if (queryMapper.countPublishedByName(name, id) > 0) {
            return NameExistVO.EXISTED;
        }
        return draftQueryService.checkName(name, id);
    }

    /**
     * 更新人姓名：缓存 → 回源 → 降级（空 Map）。
     *
     * <p>缓存按「排序后的 id 列表」做键，保证同一页多次刷新命中同一条缓存；
     * 跨页命中率不高，但热门页与翻页重复请求能省掉大部分 gRPC 调用。</p>
     */
    private Map<Long, String> loadUpdaterNames(List<Long> ids) {
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        String key = "course:page:updater-names:" + joinIds(ids);
        try {
            return cacheHelper.getOrLoad(key, new TypeReference<Map<Long, String>>() {
            }, UPDATER_NAME_TTL, DEGRADED_TTL, () -> queryUpdaterNames(ids));
        } catch (Exception e) {
            log.warn("课程分页补充更新人失败，降级为不显示姓名：{}", e.toString());
            return new HashMap<>();
        }
    }

    private Map<Long, String> queryUpdaterNames(List<Long> ids) {
        try {
            return userClient.queryUserByIds(ids).stream()
                    .collect(Collectors.toMap(UserDTO::getId, UserDTO::getName, (left, right) -> left));
        } catch (Exception e) {
            // 跨服务失败不能拖垮列表：姓名只是附加信息
            log.warn("调用 user-service 查询更新人失败，降级为空：{}", e.toString());
            return new HashMap<>();
        }
    }

    /** 报名人数：同上，缓存 → 回源 → 降级为 0（由调用处 getOrDefault 处理）。 */
    private Map<Long, Integer> loadEnrollCounts(List<Long> ids) {
        if (ids.isEmpty()) {
            return new HashMap<>();
        }
        String key = "course:page:enroll-counts:" + joinIds(ids);
        try {
            return cacheHelper.getOrLoad(key, new TypeReference<Map<Long, Integer>>() {
            }, SOLD_COUNT_TTL, DEGRADED_TTL, () -> queryEnrollCounts(ids));
        } catch (Exception e) {
            log.warn("课程分页补充报名人数失败，降级为 0：{}", e.toString());
            return new HashMap<>();
        }
    }

    private Map<Long, Integer> queryEnrollCounts(List<Long> ids) {
        try {
            return tradeClient.countEnrollNumOfCourse(ids);
        } catch (Exception e) {
            log.warn("调用 trade-service 统计报名人数失败，降级为 0：{}", e.toString());
            return new HashMap<>();
        }
    }

    @Override
    @Transactional(readOnly = true)
    public CourseStatsVO queryStats() {
        CourseStatsVO vo = queryMapper.selectCourseStats();
        if (vo == null) {
            vo = new CourseStatsVO();
        }
        long pending = vo.getPendingCount() == null ? 0L : vo.getPendingCount();
        long onShelf = vo.getOnShelfCount() == null ? 0L : vo.getOnShelfCount();
        long offShelf = vo.getOffShelfCount() == null ? 0L : vo.getOffShelfCount();
        long finished = vo.getFinishedCount() == null ? 0L : vo.getFinishedCount();
        vo.setPendingCount(pending);
        vo.setOnShelfCount(onShelf);
        vo.setOffShelfCount(offShelf);
        vo.setFinishedCount(finished);
        vo.setTotal(pending + onShelf + offShelf + finished);
        return vo;
    }

    private String joinIds(List<Long> ids) {
        return ids.stream().sorted().map(String::valueOf).collect(Collectors.joining(","));
    }
}
