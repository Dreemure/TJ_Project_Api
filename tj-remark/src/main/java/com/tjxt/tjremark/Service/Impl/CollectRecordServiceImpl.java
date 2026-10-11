package com.tjxt.tjremark.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjremark.Entity.CollectRecord;
import com.tjxt.tjremark.Mapper.CollectRecordMapper;
import com.tjxt.tjremark.Model.Dto.CollectFormDTO;
import com.tjxt.tjremark.Model.Query.CollectPageQuery;
import com.tjxt.tjremark.Model.Vo.CollectVO;
import com.tjxt.tjremark.Service.ICollectRecordService;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Constants.LikeBizType;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 * 收藏记录表 服务实现类
 * </p>
 *
 * <p><b>为什么收藏不像点赞那样提供 DB 版 / Redis 版两个实现</b>：点赞是"写多读多、
 * 可容忍最终一致"的场景，所以老项目给了 Redis 版 + 定时任务聚合；收藏是"用户点开
 * 我的收藏必须看到刚收藏的课程"的强一致诉求，且数据量小得多，直接落库最简单也最不容易错。
 * 两者用同一个表结构，但实现策略不同是**业务决定的**，不是写法不一致。</p>
 *
 * <p><b>为什么直接注入 {@link CourseGrpcClient} 而不用 HTTP 调课程服务</b>：
 * 项目内部的服务间调用统一走 gRPC（SDK 的 {@code *GrpcClient}），
 * 客户端内部已经把 proto → DTO 的转换和**异常降级**（失败返回空列表）做完了，
 * 这里只要再兜一层"结果为空"即可。SDK 的 {@code GrpcClientRegistrationAutoConfiguration}
 * 已为 course-service 注册 Stub（通道地址在 Nacos 的 shared-spring.yaml），
 * 所以这个 Bean 在本服务里一定存在，不需要额外配置。</p>
 *
 * @author 虎哥
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CollectRecordServiceImpl extends ServiceImpl<CollectRecordMapper, CollectRecord>
        implements ICollectRecordService {

    /**
     * 默认业务类型：契约规定 {@code bizType} 为空时按 COURSE 处理（与 schema 里
     * {@code biz_type} 列的 {@code DEFAULT 'COURSE'} 对齐）。
     *
     * <p>取值引用 SDK 的 {@link LikeBizType#COURSE} 而不是裸字面量 {@code "COURSE"}：
     * 收藏与点赞共用 {@code bizType} 这个字段（收藏表、点赞表、Redis 里的 key 都是同一个值），
     * 裸字面量一旦与 SDK 常量漂移（大小写、空格），就会变成"按 COURSE 存、按 COURSE 查不到"
     * 这种不报错的静默故障 —— 让 SDK 常量当唯一真相源，改的时候只需要改一处。</p>
     */
    private static final String DEFAULT_BIZ_TYPE = LikeBizType.COURSE;

    /** 课程服务 gRPC 客户端（收藏分页要拿课程标题与封面） */
    private final CourseGrpcClient courseClient;

    @Override
    public void addCollectRecord(CollectFormDTO collectDTO) {
        // 1.获取登录用户id（HTTP 来自网关透传的 user-info 头，由 UserContextFilter 写入 UserContext）
        Long userId = UserContext.getUser();
        //    取不到用户说明这条链路没有身份（未登录 / 未经网关直连）。
        //    这里与点赞保持一致：**不抛错、不做任何写入**（未登录请求在网关就被拦了，
        //    走到这里只可能是内部直连或上下文丢失，此时"给谁收藏"根本无从谈起）。
        if (userId == null) {
            log.warn("未登录用户尝试收藏，已忽略：bizId={}, bizType={}", collectDTO.getBizId(), collectDTO.getBizType());
            return;
        }
        // 2.归一化业务类型（契约：为空默认 COURSE）
        String bizType = normalizeBizType(collectDTO.getBizType());
        // 3.按 collected 决定是收藏还是取消收藏（与点赞的 liked 同一个套路）
        //   用 Boolean.TRUE.equals 而不是直接拆箱：DTO 上虽然有 @NotNull，但内部调用
        //   不经过参数校验，多这一层判断可以彻底避免 NPE，代价可以忽略。
        if (Boolean.TRUE.equals(collectDTO.getCollected())) {
            collect(userId, collectDTO.getBizId(), bizType);
        } else {
            cancelCollect(userId, collectDTO.getBizId(), bizType);
        }
    }

    @Override
    public Set<Long> isBizCollected(List<Long> bizIds) {
        // 1.获取登录用户id
        Long userId = UserContext.getUser();
        // 2.取不到用户或入参为空时返回空集合（理由见接口注释：调用方只用来回显一个图标）
        if (userId == null || CollUtils.isEmpty(bizIds)) {
            return CollUtils.emptySet();
        }
        // 3.查询收藏记录
        //   【为什么不按 bizType 过滤】契约里 /list 只有 bizIds 一个参数，
        //   且点赞状态同样不区分业务类型 —— "我收藏过 id=1 的东西"对回显来说已经够用；
        //   真要区分，bizId 本身在业务上也不会跨类型复用（课程id 与笔记id 不同源）。
        List<CollectRecord> list = lambdaQuery()
                .in(CollectRecord::getBizId, bizIds)
                .eq(CollectRecord::getUserId, userId)
                .list();
        // 4.返回结果（只回 bizId，前端拿它做 Set 判断）
        return list.stream().map(CollectRecord::getBizId).collect(Collectors.toSet());
    }

    @Override
    public PageDTO<CollectVO> queryMyCollectPage(CollectPageQuery query) {
        // 1.获取登录用户id
        Long userId = UserContext.getUser();
        if (userId == null) {
            // 与 /list 的降级策略一致：未登录时返回空分页，而不是抛错让页面白屏
            return PageDTO.empty(0L, 0L);
        }
        // 2.分页条件：只查自己的收藏，按收藏时间倒序（走 idx_user_create）
        //   不用 query.toMpPage()：那个方法会把前端传的 sortBy 原样拼成 order by 列名，
        //   而"我的收藏"只有一种合理排序，没必要把这个口子放开。
        Page<CollectRecord> p = new Page<>(query.getPageNo(), query.getPageSize());
        String bizType = normalizeBizType(query.getBizType());
        Page<CollectRecord> page = lambdaQuery()
                .eq(CollectRecord::getUserId, userId)
                .eq(CollectRecord::getBizType, bizType)
                .orderByDesc(CollectRecord::getCreateTime)
                .page(p);
        // 3.非空判断
        List<CollectRecord> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }
        // 4.跨服务补齐标题与封面（只有课程需要，其它业务类型暂时没有对应的下游服务）
        Map<Long, CourseSimpleInfoDTO> courseMap = DEFAULT_BIZ_TYPE.equals(bizType)
                ? loadCourseInfos(records)
                : CollUtils.emptyMap();
        // 5.处理VO
        List<CollectVO> list = new ArrayList<>(records.size());
        for (CollectRecord r : records) {
            CollectVO v = new CollectVO();
            v.setId(r.getId());
            v.setBizId(r.getBizId());
            v.setBizType(r.getBizType());
            v.setCreateTime(r.getCreateTime());
            // 5.1.课程信息（可能查不到：课程被删或课程服务不可用，此时 title/coverUrl 保持 null）
            CourseSimpleInfoDTO course = courseMap.get(r.getBizId());
            if (course != null) {
                v.setTitle(course.getName());
                v.setCoverUrl(course.getCoverUrl());
            }
            list.add(v);
        }
        return PageDTO.of(page, list);
    }

    /**
     * 收藏（写库）。
     *
     * <p><b>为什么要"先查后插"而不是直接 insert 靠唯一键报错来控制流程</b>：
     * 唯一键 {@code uk_user_biz} 是并发安全的最后一道防线，但正常情况下（顺序重复点击）
     * 走"先查"就能直接返回，不必让数据库抛异常 —— 异常在 MySQL 里是昂贵操作，
     * 也会在日志里留下误导性的错误堆栈。两者结合才是完整方案：</p>
     * <ol>
     *   <li>先查：顺序重复收藏 → 直接结束（幂等，无副作用）；</li>
     *   <li>插入时兜住 {@link DuplicateKeyException}：并发下两个请求同时通过"先查"，
     *       后一条会被唯一键挡下。收藏本身是幂等的，被唯一键挡下等价于"已经收藏过了"，
     *       不是错误，所以这里吞掉并记 debug 日志。</li>
     * </ol>
     *
     * @return true 表示本次确实新增了一条收藏
     */
    private boolean collect(Long userId, Long bizId, String bizType) {
        // 1.查询是否已经收藏过（MyBatis-Plus 3.5.x 的 count() 返回 long）
        long count = lambdaQuery()
                .eq(CollectRecord::getUserId, userId)
                .eq(CollectRecord::getBizId, bizId)
                .eq(CollectRecord::getBizType, bizType)
                .count();
        // 2.已存在则直接结束（幂等）
        if (count > 0) {
            log.debug("重复收藏，已忽略：userId={}, bizId={}, bizType={}", userId, bizId, bizType);
            return false;
        }
        // 3.不存在则新增
        CollectRecord record = new CollectRecord();
        record.setUserId(userId);
        record.setBizId(bizId);
        record.setBizType(bizType);
        try {
            // 没有事务：单条 insert 各自提交，"先查后插"的并发窗口由唯一键兜住。
            // 包事务反而会让 DuplicateKeyException 延迟到提交时才抛出（这里就接不住了）。
            save(record);
        } catch (DuplicateKeyException e) {
            log.debug("并发收藏命中唯一键，视为已收藏：userId={}, bizId={}, bizType={}", userId, bizId, bizType);
            return false;
        }
        return true;
    }

    /**
     * 取消收藏（删记录）。
     *
     * <p>用删行而不是打删除标记：收藏关系没有"历史"价值，
     * 而且取消后再次收藏应当刷新收藏时间（重新 insert 会拿到新的 create_time），
     * 这与"我的收藏按收藏时间倒序"的语义一致。</p>
     *
     * @return true 表示确实删掉了一条（即本次真的取消了收藏）
     */
    private boolean cancelCollect(Long userId, Long bizId, String bizType) {
        LambdaQueryWrapper<CollectRecord> wrapper = Wrappers.lambdaQuery(CollectRecord.class)
                .eq(CollectRecord::getUserId, userId)
                .eq(CollectRecord::getBizId, bizId)
                .eq(CollectRecord::getBizType, bizType);
        return remove(wrapper);
    }

    /**
     * 批量查询收藏记录对应的课程信息（标题 + 封面）。
     *
     * <p><b>为什么一次批量查而不是循环单查</b>：一页最多几十条收藏，
     * 循环调用就是几十次 gRPC 往返；SDK 的 {@code getSimpleInfoList} 本身就是批量接口。</p>
     *
     * <p><b>降级为什么放在这里</b>：{@code CourseGrpcClient} 已经把状态异常降级成了空列表，
     * 但"空列表"也可能是"课程确实被删了"。两种情况对收藏列表的处理是一样的 ——
     * 只返回 bizId/bizType，标题与封面留空，不因为下游不可用就让整个分页失败。</p>
     *
     * @param records 当前页的收藏记录
     * @return bizId → 课程简要信息；查不到时返回空 Map
     */
    private Map<Long, CourseSimpleInfoDTO> loadCourseInfos(List<CollectRecord> records) {
        // 1.收集去重后的课程id（同一课程不会被收藏两次，但保留去重更稳）
        Set<Long> courseIds = records.stream()
                .map(CollectRecord::getBizId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (CollUtils.isEmpty(courseIds)) {
            return CollUtils.emptyMap();
        }
        // 2.跨服务批量查询
        List<CourseSimpleInfoDTO> courses = courseClient.getSimpleInfoList(new ArrayList<>(courseIds));
        if (CollUtils.isEmpty(courses)) {
            log.warn("未查询到课程信息，收藏列表将不返回标题与封面：courseIds={}", courseIds);
            return CollUtils.emptyMap();
        }
        // 3.转成 Map 便于按 bizId 取
        Map<Long, CourseSimpleInfoDTO> courseMap = new HashMap<>(courses.size());
        for (CourseSimpleInfoDTO course : courses) {
            if (course != null && course.getId() != null) {
                courseMap.put(course.getId(), course);
            }
        }
        return courseMap;
    }

    /**
     * 归一化业务类型：为空（null / 空串 / 空白）时统一按 {@link #DEFAULT_BIZ_TYPE} 处理。
     *
     * <p>写库与查分页都走这个方法，保证"收藏时按 COURSE 存、查的时候也按 COURSE 查"，
     * 不会出现前端不传 bizType 就查不到自己刚收藏的数据这种问题。</p>
     */
    private String normalizeBizType(String bizType) {
        return StringUtils.isBlank(bizType) ? DEFAULT_BIZ_TYPE : bizType;
    }
}
