package com.tjxt.tjcourse.Service.Impl;

import com.alibaba.fastjson2.TypeReference;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Model.Response.PageQuery;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjcourse.Constants.CourseCacheKeys;
import com.tjxt.tjcourse.Entity.Course;
import com.tjxt.tjcourse.Entity.CourseEvaluation;
import com.tjxt.tjcourse.Entity.CourseEvaluationReply;
import com.tjxt.tjcourse.Mapper.CourseEvaluationMapper;
import com.tjxt.tjcourse.Mapper.CourseEvaluationReplyMapper;
import com.tjxt.tjcourse.Mapper.CourseMapper;
import com.tjxt.tjcourse.Model.Dto.CourseEvaluationFormDTO;
import com.tjxt.tjcourse.Model.Dto.CourseEvaluationPageQuery;
import com.tjxt.tjcourse.Model.Dto.CourseEvaluationReplyFormDTO;
import com.tjxt.tjcourse.Model.Vo.CourseEvaluationReplyVO;
import com.tjxt.tjcourse.Model.Vo.CourseEvaluationSummaryVO;
import com.tjxt.tjcourse.Model.Vo.CourseEvaluationVO;
import com.tjxt.tjcourse.Service.ICourseEvaluationService;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 课程评价服务实现。
 *
 * @author Dream
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseEvaluationServiceImpl extends ServiceImpl<CourseEvaluationMapper, CourseEvaluation>
        implements ICourseEvaluationService {

    private static final Duration SUMMARY_TTL = Duration.ofMinutes(5);
    private static final Duration NULL_TTL = Duration.ofSeconds(45);

    /** 好评的分数线：4 星及以上算好评（好评率 = 4-5 星占比） */
    private static final int GOOD_SCORE = 4;

    /** 用户服务的 gRPC 客户端：批量查昵称与头像（SDK 自动装配） */
    private final UserGrpcClient userClient;

    private final RedisCacheHelper cacheHelper;
    private final CourseMapper courseMapper;
    private final CourseEvaluationReplyMapper replyMapper;

    @Override
    @Transactional
    public void saveEvaluation(CourseEvaluationFormDTO form) {
        // 1.评价人从 UserContext 取，不从入参取 —— 否则等于允许替别人评价
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new BadRequestException("未登录");
        }
        Long courseId = form.getCourseId();
        // 同一门课的评价与汇总分在同一事务内更新。
        Course course = courseMapper.selectOne(Wrappers.lambdaQuery(Course.class)
                .select(Course::getId)
                .eq(Course::getId, courseId)
                .last("FOR UPDATE"));
        if (course == null) {
            throw new BadRequestException("课程不存在");
        }
        getBaseMapper().upsert(new CourseEvaluation()
                .setCourseId(courseId)
                .setUserId(userId)
                .setScore(form.getScore())
                .setContent(form.getContent() == null ? null : form.getContent().strip())
                .setAnonymous(Boolean.TRUE.equals(form.getAnonymous())));
        refreshCourseScore(courseId);
        evictSummaryAfterCommit(courseId);
    }

    @Override
    public void saveReply(Long evaluationId, CourseEvaluationReplyFormDTO form) {
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new BadRequestException("未登录");
        }
        if (getById(evaluationId) == null) {
            throw new BadRequestException("评价不存在");
        }
        Long parentId = form.getParentId();
        if (parentId != null) {
            CourseEvaluationReply parent = replyMapper.selectById(parentId);
            if (parent == null || !parent.getEvaluationId().equals(evaluationId)) {
                throw new BadRequestException("回复对象不存在或不属于这条评价");
            }
        }
        replyMapper.insert(new CourseEvaluationReply()
                .setEvaluationId(evaluationId)
                .setParentId(parentId)
                .setUserId(userId)
                .setContent(form.getContent().strip()));
    }

    @Override
    public PageDTO<CourseEvaluationReplyVO> queryReplies(Long evaluationId, PageQuery query) {
        Page<CourseEvaluationReply> request = new Page<>(query.getPageNo(), Math.min(query.getPageSize(), 50));
        request.addOrder(OrderItem.desc("id"));
        Page<CourseEvaluationReply> page = replyMapper.selectPage(request,
                Wrappers.lambdaQuery(CourseEvaluationReply.class)
                        .eq(CourseEvaluationReply::getEvaluationId, evaluationId));
        List<CourseEvaluationReply> rows = page.getRecords();
        Set<Long> parentIds = rows.stream()
                .map(CourseEvaluationReply::getParentId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Long> parentUsers = parentIds.isEmpty() ? Map.of()
                : replyMapper.selectByIds(parentIds).stream().collect(Collectors.toMap(
                        CourseEvaluationReply::getId, CourseEvaluationReply::getUserId));
        Set<Long> userIds = new HashSet<>(parentUsers.values());
        rows.forEach(row -> userIds.add(row.getUserId()));
        Map<Long, UserDTO> users = queryUsers(userIds);
        return PageDTO.of(page, rows.stream()
                .map(row -> new CourseEvaluationReplyVO(
                        row.getId(), row.getParentId(), replyUserName(users.get(row.getUserId())),
                        row.getParentId() == null ? null
                                : replyUserName(users.get(parentUsers.get(row.getParentId()))),
                        row.getContent(), row.getCreateTime()))
                .toList());
    }

    private String replyUserName(UserDTO user) {
        return user == null || user.getName() == null || user.getName().isBlank()
                ? "学员" : user.getName();
    }

    /** 将课程表中的展示分同步为评价明细的平均分，单位为十分制整数。 */
    private void refreshCourseScore(Long courseId) {
        QueryWrapper<CourseEvaluation> wrapper = new QueryWrapper<>();
        wrapper.select("AVG(score) AS avg_score").eq("course_id", courseId);
        Map<String, Object> row = getBaseMapper().selectMaps(wrapper).stream().findFirst().orElse(null);
        double average = row == null ? 0D : toDouble(row, "avg_score");
        courseMapper.updateEvaluationScore(courseId, (int) Math.round(average * 10));
    }

    @Override
    public PageDTO<CourseEvaluationVO> queryEvaluationPage(CourseEvaluationPageQuery query) {
        // 1.分页 + 固定排序：评价时间倒序（走 idx_course_time）。
        //   不放开 query.sortBy —— 那会直接把前端传的列名拼进 order by（见 Query 的类注释）。
        Page<CourseEvaluation> page = query.toMpPage(OrderItem.desc("create_time"), OrderItem.desc("id"));
        page = lambdaQuery()
                .eq(CourseEvaluation::getCourseId, query.getCourseId())
                .page(page);
        // 2.转 VO（含匿名脱敏 + 批量补用户昵称/头像）
        return PageDTO.of(page, toVoList(page.getRecords()));
    }

    @Override
    public CourseEvaluationSummaryVO queryEvaluationSummary(Long courseId) {
        return cacheHelper.getOrLoad(
                CourseCacheKeys.courseEvaluationSummary(courseId),
                new TypeReference<CourseEvaluationSummaryVO>() {
                },
                SUMMARY_TTL,
                NULL_TTL,
                () -> loadEvaluationSummary(courseId));
    }

    private CourseEvaluationSummaryVO loadEvaluationSummary(Long courseId) {
        CourseEvaluationSummaryVO vo = new CourseEvaluationSummaryVO();
        vo.setCourseId(courseId);
        // 让数据库算聚合：列表是分页的，前端拿当前页算出来的只是"这一页的平均分"
        QueryWrapper<CourseEvaluation> wrapper = new QueryWrapper<>();
        wrapper.select(
                        "COUNT(*) AS total",
                        "AVG(score) AS avg_score",
                        "SUM(CASE WHEN score >= " + GOOD_SCORE + " THEN 1 ELSE 0 END) AS good_count")
                .eq("course_id", courseId);
        Map<String, Object> row = getBaseMapper().selectMaps(wrapper).stream().findFirst().orElse(null);
        if (row == null) {
            vo.setAvgScore(0D);
            vo.setTotal(0L);
            vo.setGoodRate(0);
            return vo;
        }
        long total = toLong(row, "total");
        // 没有任何评价时 COUNT=0、AVG/SUM 都是 NULL —— 逐个判空，避免拆箱 NPE
        double avg = toDouble(row, "avg_score");
        long good = toLong(row, "good_count");
        vo.setTotal(total);
        // 平均分保留 1 位小数（前端直接展示，不做二次计算）
        vo.setAvgScore(Math.round(avg * 10) / 10.0);
        // 好评率是整数百分比；total=0 时不能做除法
        vo.setGoodRate(total == 0 ? 0 : (int) Math.round(good * 100.0 / total));
        return vo;
    }

    private void evictSummaryAfterCommit(Long courseId) {
        cacheHelper.evictAfterCommit(CourseCacheKeys.courseEvaluationSummary(courseId));
    }

    @Override
    public CourseEvaluationVO queryMyEvaluation(Long courseId) {
        Long userId = UserContext.getUser();
        // 未登录返回 null 而不是抛异常：这是给按钮状态用的查询，没登录就是"没评价过"
        if (userId == null) {
            return null;
        }
        CourseEvaluation mine = lambdaQuery()
                .eq(CourseEvaluation::getCourseId, courseId)
                .eq(CourseEvaluation::getUserId, userId)
                .one();
        if (mine == null) {
            return null;
        }
        // 自己的评价不脱敏：匿名是"对别人匿名"，自己当然要看到自己的内容才能改
        CourseEvaluationVO vo = toVo(mine);
        UserDTO self = queryUsers(Set.of(userId)).get(userId);
        if (self != null) {
            vo.setUserName(self.getName());
            vo.setUserIcon(self.getIcon());
        }
        return vo;
    }

    /**
     * 实体列表 → VO 列表，并做两件出参层的事：
     * <ol>
     *   <li><b>匿名脱敏</b>：{@code anonymous=true} 的行不带昵称/头像，也<b>不带 userId</b>
     *       （带了就能反查，匿名形同虚设）；</li>
     *   <li><b>批量补用户信息</b>：一次 gRPC 把本页涉及的用户全查回来，
     *       不在循环里逐条查（N+1）。</li>
     * </ol>
     */
    private List<CourseEvaluationVO> toVoList(List<CourseEvaluation> records) {
        if (CollUtils.isEmpty(records)) {
            return new ArrayList<>();
        }
        // 1.先算出"需要查用户信息"的 id：匿名的不查，少一次无用查询
        Set<Long> userIds = records.stream()
                .filter(r -> !Boolean.TRUE.equals(r.getAnonymous()))
                .map(CourseEvaluation::getUserId)
                .collect(Collectors.toSet());
        Map<Long, UserDTO> userMap = queryUsers(userIds);
        // 2.逐条转 VO
        List<CourseEvaluationVO> list = new ArrayList<>(records.size());
        for (CourseEvaluation record : records) {
            CourseEvaluationVO vo = toVo(record);
            if (!Boolean.TRUE.equals(record.getAnonymous())) {
                UserDTO user = userMap.get(record.getUserId());
                if (user != null) {
                    vo.setUserName(user.getName());
                    vo.setUserIcon(user.getIcon());
                }
            }
            list.add(vo);
        }
        return list;
    }

    /** 实体 → VO（不含用户信息；匿名脱敏在调用方按需处理） */
    private CourseEvaluationVO toVo(CourseEvaluation record) {
        CourseEvaluationVO vo = new CourseEvaluationVO();
        vo.setId(record.getId());
        vo.setCourseId(record.getCourseId());
        vo.setScore(record.getScore());
        vo.setContent(record.getContent());
        vo.setAnonymous(record.getAnonymous());
        vo.setCreateTime(record.getCreateTime());
        return vo;
    }

    /**
     * 批量查用户信息。
     *
     * <p>空集合直接返回空 Map：gRPC 调用没必要为了 0 个 id 走一次网络。</p>
     */
    private Map<Long, UserDTO> queryUsers(Set<Long> userIds) {
        if (CollUtils.isEmpty(userIds)) {
            return new HashMap<>();
        }
        List<UserDTO> users = userClient.queryUserByIds(userIds);
        if (CollUtils.isEmpty(users)) {
            return new HashMap<>();
        }
        return users.stream().collect(Collectors.toMap(UserDTO::getId, u -> u, (a, b) -> a));
    }

    /**
     * 从聚合结果里取 long。
     *
     * <p>列名大小写不敏感地取：MySQL 原样返回别名，而部分驱动/兼容模式（H2 等）会转成大写，
     * 写死一个大小写会在换库时静默取到 null。</p>
     */
    private long toLong(Map<String, Object> row, String key) {
        Object value = getIgnoreCase(row, key);
        return value instanceof Number number ? number.longValue() : 0L;
    }

    /** 从聚合结果里取 double（同上：大小写不敏感） */
    private double toDouble(Map<String, Object> row, String key) {
        Object value = getIgnoreCase(row, key);
        return value instanceof Number number ? number.doubleValue() : 0D;
    }

    private Object getIgnoreCase(Map<String, Object> row, String key) {
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (key.equalsIgnoreCase(entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }
}
