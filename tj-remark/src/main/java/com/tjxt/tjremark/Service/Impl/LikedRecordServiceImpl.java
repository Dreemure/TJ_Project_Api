package com.tjxt.tjremark.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjremark.Entity.LikedRecord;
import com.tjxt.tjremark.Mapper.LikedRecordMapper;
import com.tjxt.tjremark.Model.Dto.LikeRecordFormDTO;
import com.tjxt.tjremark.Service.ILikedRecordService;
import com.tjxt.tjmicroservice.Model.Dto.Remark.LikedTimesDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 * 点赞记录表 服务实现类（DB 版，**当前不是 Spring Bean**）
 * </p>
 *
 * <p><b>为什么没有 {@code @Service}</b>：老项目就是把这里的 {@code @Service} 注释掉、
 * 只让 {@link LikedRecordServiceRedisImpl} 生效的（详见那个类的类注释）。
 * 新项目原样保留这个"注释即开关"的选择：两个实现类同时在源码里，
 * 但容器里只有一个 {@code ILikedRecordService} Bean，不存在歧义。</p>
 *
 * <p><b>它现在还编译得过吗</b>：会 —— 它依赖的注解、基类、工具类都在，
 * 只是没人实例化它。要切回 DB 版，把 {@code @Service} 打开、
 * 同时注释掉 Redis 版上的 {@code @Service} 即可（两者**不能同时**打开）。</p>
 *
 * <p><b>DB 版与 Redis 版的语义差异</b>：DB 版每次点赞都实时 {@code count(*)} 出总数并立刻发 MQ，
 * 好处是数据强一致；代价是热门内容点赞会打出大量 {@code count} 查询与 MQ 消息。
 * 另外 DB 版没有 {@code readLikedTimesAndSendMessage} 的实现（DB 里没有"待通知的增量"这一概念），
 * 所以它下面那个方法是空实现 —— 定时任务在 DB 版下等于空转，这是老代码的既有事实。</p>
 *
 * @author 虎哥
 */
@Slf4j
// @Service  ← 与老项目一致：故意注释掉，让 Redis 版成为唯一实现
@RequiredArgsConstructor
public class LikedRecordServiceImpl extends ServiceImpl<LikedRecordMapper, LikedRecord>
        implements ILikedRecordService {

    /** 消息发送助手（SCSt 版；老项目是 RabbitMqHelper） */
    private final StreamMqHelper mqHelper;

    @Override
    public void addLikeRecord(LikeRecordFormDTO recordDTO) {
        // 1.基于前端的参数，判断是执行点赞还是取消点赞
        boolean success = recordDTO.getLiked() ? like(recordDTO) : unlike(recordDTO);
        // 2.判断是否执行成功，如果失败，则直接结束
        if (!success) {
            return;
        }
        // 3.如果执行成功，统计点赞总数
        //   注意 MyBatis-Plus 3.5.x 的 count() 返回 long（老项目是 Integer）—— 照抄会编译不过
        //   ★ 必须带 biz_type：点赞数是按业务类型分桶的（Redis 版对应 likes:times:type:{bizType}），
        //     只按 bizId 数会把「同号的笔记赞」也算进回答的点赞数里。
        long likedTimes = lambdaQuery()
                .eq(LikedRecord::getBizId, recordDTO.getBizId())
                .eq(LikedRecord::getBizType, recordDTO.getBizType())
                .count();
        // 4.发送MQ通知（同 Redis 版：绑定名唯一确定 routingKey，key 在 remark-service.yaml 里）
        mqHelper.send(
                MqConstants.Binding.LIKE_RECORD_OUT,
                LikedTimesDTO.of(recordDTO.getBizId(), (int) likedTimes));
    }

    @Override
    public Set<Long> isBizLiked(List<Long> bizIds, String bizType) {
        // 1.获取登录用户id（HTTP 与 gRPC 两条链路都写 tj-common 的 UserContext）
        Long userId = UserContext.getUser();
        // 2.取不到用户或入参为空时返回空集合（理由见接口注释：调用方只用来回显图标，不应该因此报错）
        if (userId == null || CollUtils.isEmpty(bizIds)) {
            return CollUtils.emptySet();
        }
        // 2.1 bizType 必传（与 Redis 版同一口径）：点赞记录按 biz_type 分桶，缺类型就无从判断查哪一类。
        //   这里返回空集合而不是"不分类查"：不分类会把不同类型的同号 id 混在一起判断，
        //   把别人的赞当成当前用户的（原始 bug）。返回空只是图标不亮，比返回错数据安全。
        //   warn 是排查"哪个调用方漏传类型"的唯一线索；不抛异常的理由同第 2 步。
        if (bizType == null || bizType.isBlank()) {
            log.warn("查询点赞状态缺少 bizType（bizType 必传），已返回空集合而不做不分类查询：userId={}, bizIds={}",
                    userId, bizIds);
            return CollUtils.emptySet();
        }
        // 3.查询点赞状态
        //    bizType 恒定参与 SQL：点赞记录按 biz_type 分桶，传了类型才只在同一类型内比较，
        //    避免"笔记id 恰好等于问题id"时误亮点赞状态（缺类型的情况已在第 2.1 步返回空）。
        List<LikedRecord> list = lambdaQuery()
                .in(LikedRecord::getBizId, bizIds)
                .eq(LikedRecord::getUserId, userId)
                .eq(LikedRecord::getBizType, bizType)
                .list();
        // 4.返回结果
        return list.stream().map(LikedRecord::getBizId).collect(Collectors.toSet());
    }

    @Override
    public Map<Long, Integer> getLikedTimes(Collection<Long> bizIds, String bizType) {
        // 0.与 Redis 版保持完全一致的口径：bizType 必传（点赞记录按类型分桶），空值返回空 Map，
        //   查不到的 bizId 不放进结果（调用方按 0 兜底）。
        //   两个实现类必须"同名方法同语义"，否则哪天切回 DB 版，前端会突然拿到不同的数字。
        //   ★ 这两个版本的"一致"是真的语义一致，不是硬凑的：
        //   DB 版 = liked_record 按 biz_id 的 count(*)（用户点一个赞就落一行，行数就是点赞数）；
        //   Redis 版 = 点赞集合 likes:set:biz:type:{bizType}:{bizId} 的 SCARD
        //   （每个点过赞的用户是集合里的一个成员，基数就是点赞数）。
        //   粒度都是"一个用户算一次"（DB 靠先查后插、Redis 靠 Set 去重），所以结果必然相同。
        //   ★ 两个版本都**不读** likes:times:type:{bizType} 那个 ZSet ——
        //   它是 readLikedTimesAndSendMessage 用 ZPOPMIN 取走即删的"待通知增量队列"，
        //   拿它当查询源会在定时任务真正跑起来后整片返回 0
        //   （详见 RedisConstants.LIKES_TIMES_KEY_PREFIX 的注释）。
        if (CollUtils.isEmpty(bizIds)) {
            return CollUtils.emptyMap();
        }
        // 0.1 缺 bizType 与 Redis 版同一口径：打 warn 后返回空 Map（"无法查询"，不是"没有数据"）。
        //     两版实现必须"同名方法同语义"，否则哪天切回 DB 版，行为会悄悄变样。
        if (bizType == null || bizType.isBlank()) {
            log.warn("查询点赞数缺少 bizType（bizType 必传），已返回空 Map 而不猜默认类型：bizIds={}", bizIds);
            return CollUtils.emptyMap();
        }
        // 1.DB 版的实现方式：对 liked_record 做实时 count（GROUP BY biz_id，一次聚合查回整批），
        //   每次调用都是 N 行聚合查询：
        //   - 好处：绝对准确，且与通知链路（定时任务有没有在跑、跑过几轮）完全无关；
        //   - 代价：热门对象的 count 会成为数据库热点，数据量大时 count 本身也慢 ——
        //     这正是生产上选 Redis 版（而本类不是 Bean）的原因：Redis 版一条 SCARD 是 O(1)，
        //     且压力落在 Redis 上，不占数据库。
        //   （老注释里"Redis 版没有这个保证"已不成立：改用 SCARD 后 Redis 版同样不受
        //     ZPOPMIN 消费的影响。）
        QueryWrapper<LikedRecord> wrapper = new QueryWrapper<>();
        wrapper.select("biz_id", "count(*) as liked_times")
                .eq("biz_type", bizType)
                .in("biz_id", bizIds)
                .groupBy("biz_id");
        List<Map<String, Object>> rows = baseMapper.selectMaps(wrapper);
        Map<Long, Integer> likedTimesMap = new HashMap<>(Math.max(1, bizIds.size()));
        if (CollUtils.isEmpty(rows)) {
            return likedTimesMap;
        }
        // 2.把聚合行搬进 Map。
        //   列名用**不区分大小写**的查找：MySQL 原样返回别名 liked_times，
        //   而 H2 之类会把未加引号的标识符折叠成大写（LIKED_TIMES），
        //   写死一种大小写会让这套代码换个数据库就静默取到 null（变成"点赞数全 0"）。
        for (Map<String, Object> row : rows) {
            Object bizIdValue = getIgnoreCase(row, "biz_id");
            Object timesValue = getIgnoreCase(row, "liked_times");
            if (bizIdValue == null || timesValue == null) {
                continue;
            }
            // MyBatis 返回的 count(*) 在 MySQL 下是 Long/BigInteger，统一按 Number 取
            likedTimesMap.put(Long.valueOf(bizIdValue.toString()), ((Number) timesValue).intValue());
        }
        return likedTimesMap;
    }

    /**
     * 从 {@code selectMaps} 的结果行里按列名取值（忽略大小写）。
     *
     * @param row       一行聚合结果（列名 → 值）
     * @param columnName 列名（或别名），不区分大小写
     * @return 列值；不存在时返回 null
     */
    private static Object getIgnoreCase(Map<String, Object> row, String columnName) {
        // 先用最常见的精确匹配（MySQL 下就是这一条命中），失败再退化成忽略大小写的遍历
        if (row.containsKey(columnName)) {
            return row.get(columnName);
        }
        for (Map.Entry<String, Object> entry : row.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(columnName)) {
                return entry.getValue();
            }
        }
        return null;
    }

    @Override
    public void readLikedTimesAndSendMessage(String bizType, int maxBizSize) {
        // DB 版没有"待通知的增量"：点赞数在 addLikeRecord 里已经实时通知过了。
        // 留空实现是为了满足接口（老项目同样如此），定时任务在 DB 版下等于空转。
        log.debug("DB 版点赞实现不参与定时任务，忽略本轮调用：bizType={}, maxBizSize={}", bizType, maxBizSize);
    }

    /**
     * 取消点赞（DB 版）。
     *
     * @return true 表示确实删掉了一行
     */
    private boolean unlike(LikeRecordFormDTO recordDTO) {
        // ★ 必须带 biz_type：不加的话，取消「笔记 123 的赞」会连带删掉「问题 123 的赞」
        //   （旧的不分类结构正是这个毛病，Redis 版已按类型分桶，DB 版口径必须一致）。
        return remove(new QueryWrapper<LikedRecord>().lambda()
                .eq(LikedRecord::getUserId, UserContext.getUser())
                .eq(LikedRecord::getBizId, recordDTO.getBizId())
                .eq(LikedRecord::getBizType, recordDTO.getBizType()));
    }

    /**
     * 点赞（DB 版）：先查重，不存在才插入。
     *
     * <p>这种"先查后插"在并发下会插入重复行（没有唯一索引），
     * 这也是生产上不选 DB 版的原因之一 —— Redis 的 Set 天然去重。</p>
     *
     * @return true 表示确实新增了一行
     */
    private boolean like(LikeRecordFormDTO recordDTO) {
        Long userId = UserContext.getUser();
        if (userId == null) {
            return false;
        }
        // 1.查询点赞记录（MyBatis-Plus 3.5.x 的 count() 返回 long）
        //   ★ 必须带 biz_type：查重也要按类型分桶，否则「笔记 123 已赞」会挡住「问题 123 的点赞」。
        long count = lambdaQuery()
                .eq(LikedRecord::getUserId, userId)
                .eq(LikedRecord::getBizId, recordDTO.getBizId())
                .eq(LikedRecord::getBizType, recordDTO.getBizType())
                .count();
        // 2.判断是否存在，如果已经存在，直接结束
        if (count > 0) {
            return false;
        }
        // 3.如果不存在，直接新增
        LikedRecord r = new LikedRecord();
        r.setUserId(userId);
        r.setBizId(recordDTO.getBizId());
        r.setBizType(recordDTO.getBizType());
        save(r);
        return true;
    }
}
