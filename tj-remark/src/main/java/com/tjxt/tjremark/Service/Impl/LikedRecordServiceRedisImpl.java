package com.tjxt.tjremark.Service.Impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.AsyncTasks;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.RequestIdUtil;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjremark.Constants.RedisConstants;
import com.tjxt.tjremark.Entity.LikedRecord;
import com.tjxt.tjremark.Mapper.LikedRecordMapper;
import com.tjxt.tjremark.Model.Dto.LikeRecordFormDTO;
import com.tjxt.tjremark.Service.ILikedRecordService;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjmicroservice.Client.LearningGrpcClient;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import com.tjxt.tjmicroservice.Constants.LikeBizType;
import com.tjxt.tjmicroservice.Model.Dto.Learning.BizOwnerDTO;
import com.tjxt.tjmicroservice.Model.Dto.Remark.LikedTimesDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Service;

import java.time.Duration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;

/**
 * Redis 点赞实现，Set 保存各类型点赞关系，SCARD 提供实时计数。
 * <p>仅为有消费端的 QA 写入 ZSet 通知队列；不同业务类型分桶存储。
 *
 * @author Dream
 */
@Slf4j
@Service
public class LikedRecordServiceRedisImpl extends ServiceImpl<LikedRecordMapper, LikedRecord>
        implements ILikedRecordService {

    /**
     * 原子完成一次点赞变更：修改用户集合、重新计算点赞数，并在 QA 类型上更新待通知队列。
     * 并发请求不会把较旧的数量最后写回队列。
     */
    private static final DefaultRedisScript<Long> LIKE_MUTATION_SCRIPT = new DefaultRedisScript<>("""
            local changed
            if ARGV[1] == '1' then
              changed = redis.call('SADD', KEYS[1], ARGV[2])
            else
              changed = redis.call('SREM', KEYS[1], ARGV[2])
            end
            if changed == 1 and ARGV[3] == '1' then
              local count = redis.call('SCARD', KEYS[1])
              redis.call('ZADD', KEYS[2], count, ARGV[4])
            end
            return changed
            """, Long.class);

    private static final DefaultRedisScript<Long> ACK_NOTIFICATIONS = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[2]) ~= ARGV[1] then return 0 end
            local removed = 0
            for i = 2, #ARGV, 2 do
                local current = redis.call('ZSCORE', KEYS[1], ARGV[i])
                if current and tonumber(current) == tonumber(ARGV[i + 1]) then
                    removed = removed + redis.call('ZREM', KEYS[1], ARGV[i])
                end
            end
            return removed
            """, Long.class);

    private static final DefaultRedisScript<Long> RELEASE_NOTIFICATION_LOCK = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StreamBridge streamBridge;

    private final StringRedisTemplate redisTemplate;

    /** 查"内容作者"（笔记 / 回答的 user_id），用于"有人赞了你"的站内通知（SDK 自动装配） */
    private final LearningGrpcClient learningClient;

    /** 投递站内通知（含跳转目标 bizId/bizType），让前端点消息能跳过去（message-api 自动装配） */
    private final MessageGrpcClient messageClient;

    /** 虚拟线程执行器：承载点赞旁路通知（查归属 + 发站内信），避免同步 RPC 阻塞点赞热路径 */
    private final Executor virtualThreadExecutor;

    public LikedRecordServiceRedisImpl(
            StreamBridge streamBridge,
            StringRedisTemplate redisTemplate,
            LearningGrpcClient learningClient,
            MessageGrpcClient messageClient,
            @Qualifier("virtualThreadExecutor") Executor virtualThreadExecutor) {
        this.streamBridge = streamBridge;
        this.redisTemplate = redisTemplate;
        this.learningClient = learningClient;
        this.messageClient = messageClient;
        this.virtualThreadExecutor = virtualThreadExecutor;
    }

    @Override
    public void addLikeRecord(LikeRecordFormDTO recordDTO) {
        if (recordDTO.getBizType() == null || !LikeBizType.ALL.contains(recordDTO.getBizType().trim())) {
            throw new BadRequestException("不支持的点赞业务类型");
        }
        recordDTO.setBizType(recordDTO.getBizType().trim());
        // 1.基于前端的参数，判断是执行点赞还是取消点赞。
        //    Lua 同时维护集合和 QA 的待通知计数，重复点赞、重复取消都返回 false。
        boolean success = mutateLike(recordDTO);
        // 2.判断是否执行成功，如果失败，则直接结束
        if (!success) {
            return;
        }
        // 3.★ 站内通知（best-effort）：把"有人赞了你的内容"异步投递给内容作者。
        //   ⚠️ 必须放在下面那个 early return **之前**：那个 return 的语义是"跳过写待通知队列"，
        //   而 NOTE 恰好是被跳过的那一类 —— 偏偏"笔记被赞"正是最需要通知的场景。
        //   先校验基础参数，再把"查内容归属 + 发站内信"整段丢给虚拟线程执行，让点赞热路径零同步 RPC 阻塞。
        if (Boolean.TRUE.equals(recordDTO.getLiked())) {
            Long likerId = UserContext.getUser();
            Long bizId = recordDTO.getBizId();
            String bizType = recordDTO.getBizType();
            if (likerId != null && bizId != null && bizId > 0 && bizType != null && !bizType.isBlank()) {
                try {
                    AsyncTasks.runAsync(() -> notifyContentOwner(likerId, bizId, bizType), virtualThreadExecutor);
                } catch (Throwable t) {
                    log.warn("提交点赞站内通知异步任务失败（不影响点赞本身）：bizType={}, bizId={}",
                            bizType, bizId, t);
                }
            }
        }
    }

    /**
     * 查询内容归属后发送站内点赞通知，跳过本人点赞及无效作者。
     * <p>NOTE 使用课程学习落点；通知失败记录日志，不回滚已完成的点赞。
     */
    private void notifyContentOwner(Long likerId, Long bizId, String bizType) {
        try {
            // 客户端契约：查不到/失败都返回 userId=0、courseId=0 的空对象，不会返回 null
            BizOwnerDTO owner = learningClient.getBizOwner(bizId, bizType);
            Long ownerId = owner == null ? null : owner.getUserId();
            // 0 = 查不到作者（约定值）；ownerId == likerId = 自己赞自己
            if (ownerId == null || ownerId <= 0 || ownerId.equals(likerId)) {
                return;
            }
            boolean isNote = LikeBizType.NOTE.equals(bizType);
            // 跳转目标：默认"原样"（QA 及将来可能新增的类型，由前端按类型决定落点）
            Long targetBizId = bizId;
            String targetBizType = bizType;
            String targetBizExt = null;
            if (isNote) {
                Long courseId = owner.getCourseId();
                if (courseId != null && courseId > 0) {
                    // 笔记 → 它所属课程的**学习页**（前端 LEARNING → /learning?id=<课程id>&sectionId=<小节id>）。
                    // 为什么落到学习页而不是课程详情页：用户收到"有人赞了你的笔记"，最想看的是
                    // 那条笔记本身所在的播放页，而不是课程的售卖页。
                    // 为什么不用笔记 id：/learning?id= 读的是课程 id，笔记 id 传过去必然落错页。
                    targetBizId = courseId;
                    targetBizType = InboxJumpType.LEARNING;
                    // 小节 id 通过 bizExt 带上：学习页需要「课程id + 小节id」两个值才能直接定位，
                    // 只有一个 bizId 装不下第二个值（见 InboxJumpType.LEARNING 的注释）。
                    // 取不到小节时留空：前端退化成"只给课程"，落到该课程的学习页（仍可跳，只是不精确）。
                    Long sectionId = owner.getSectionId();
                    targetBizExt = sectionId != null && sectionId > 0 ? String.valueOf(sectionId) : null;
                } else {
                    // courseId 缺失：不给目标（全部为 null），只发一条纯信息通知。
                    // 为什么不用笔记 id 兜底：它在前端没有对应路由，给了就是"点了跳错页"，
                    // 比"点了只标记已读"更糟 —— 前者会误导用户，后者只是少一个便利。
                    targetBizId = null;
                    targetBizType = null;
                }
            }
            messageClient.createInboxNotice(
                    ownerId,
                    // 点赞的"业务类型"（字符串）与通知的"分类"（数字）是两回事，用常量显式映射，
                    // 不靠数值巧合强转（见 InboxNoticeType 的类注释）。
                    // ★ 分类只跟内容类型走（NOTE→1 / QA→2），不跟上面的跳转目标走：
                    //   分类决定消息归到前端哪个标签页，跳转目标决定点进去去哪。
                    InboxNoticeType.fromLikeBizType(bizType),
                    isNote ? "收到新的笔记点赞" : "收到新的回答点赞",
                    isNote ? "有人赞了你的笔记，点击查看" : "有人赞了你的回答，点击查看",
                    targetBizId,
                    targetBizType,
                    targetBizExt);
        } catch (Throwable e) {
            // 绝不外抛：见方法注释"为什么整段 try/catch"
            log.warn("投递点赞站内通知失败（不影响点赞本身）：bizType={}, bizId={}",
                    bizType, bizId, e);
        }
    }

    @Override
    public Set<Long> isBizLiked(List<Long> bizIds, String bizType) {
        // 1.获取登录用户id（HTTP 链路来自网关透传的 user-info 头，
        //   gRPC 链路来自 UserRelayServerInterceptor，两者都写的是 tj-common 的 UserContext）
        Long userId = UserContext.getUser();
        // 2.取不到用户 / 入参为空时直接返回空集合：
        //   - 取不到用户说明这条链路没有身份（未登录 / 未经网关直连），"谁点过赞"无从谈起；
        //   - 这里必须降级而不是抛错，理由见接口注释（调用方只用来回显一个图标）。
        if (userId == null || CollUtils.isEmpty(bizIds)) {
            return CollUtils.emptySet();
        }
        // 2.1 bizType 也是必传的：点赞集合的 key 里带着业务类型，没有类型就定位不到集合。
        //   为什么返回空集合而不是"不分类查"：不分类正是 GET /v2/likes/list 的原始 bug ——
        //   QA 与 NOTE 的同号 id 混在一起，会把**别人的**赞当成当前用户点过的。
        //   返回空的后果只是"图标不亮"（调用方按未点赞展示），比返回错数据轻得多；
        //   同时打一条 warn 方便定位是哪个调用方漏传了 bizType。
        //   不抛异常：调用方只用来回显图标，抛错会把整个列表查询带崩。
        if (bizType == null || bizType.isBlank()) {
            log.warn("查询点赞状态缺少 bizType（bizType 必传），已返回空集合而不做不分类查询：userId={}, bizIds={}",
                    userId, bizIds);
            return CollUtils.emptySet();
        }
        // 3.逐个判断"当前用户是否在该业务对象的点赞集合里"
        //   【与老项目的一处有意差异】老项目用 executePipelined + StringRedisConnection.sIsMember
        //   做管道批处理；新项目的 Spring Data Redis 里这层连接 API 已过时
        //   （同样的处理见 tj-promotion 的 CouponServiceImpl：那里也把 executePipelined 换成了等价写法）。
        //   批量大小只有一屏数据（几十个 bizId），管道省下的是几十次 RTT 的量级，
        //   换来的是"用了过时 API、以后升级 Redis 客户端要再改一次"，不划算。
        //   key 由 RedisConstants.bizLikedKey 统一拼：bizType 已在上一步判过非空白，
        //   拼出来的必然是类型化 key（likes:set:biz:type:{bizType}:{bizId}），不存在旧结构。
        Set<Long> likedBizIds = new HashSet<>(bizIds.size());
        for (Long bizId : bizIds) {
            if (bizId == null) {
                continue;
            }
            Boolean member = redisTemplate.opsForSet()
                    .isMember(RedisConstants.bizLikedKey(bizType, bizId), userId.toString());
            if (Boolean.TRUE.equals(member)) {
                likedBizIds.add(bizId);
            }
        }
        // 4.返回结果
        return likedBizIds;
    }

    @Override
    public Map<Long, Integer> getLikedTimes(Collection<Long> bizIds, String bizType) {
        // 1.bizType 必传：点赞集合的 key 里带着业务类型（likes:set:biz:type:{bizType}:{bizId}），
        //   没有类型就无法定位 key。这里直接返回空 Map 而不是"猜一个类型"或"遍历所有类型"：
        //   - 猜错类型会返回**别的业务类型**的点赞数，那是错误数据，比返回空（上层按 0 展示）严重；
        //   - 遍历所有类型同样不成立，因为同一个 bizId 在 QA / NOTE 下都有可能有值，
        //     合并时无法判断该取哪一个。
        //   注意：**空值不等于 0**。返回空 Map 的含义是"查不到/无法查"，由调用方（SDK 客户端与
        //   tj-learning）统一按 0 兜底，本层不替它们决定展示成什么。
        if (CollUtils.isEmpty(bizIds)) {
            return CollUtils.emptyMap();
        }
        // 1.1 缺 bizType 时同样打一条 warn 再返回空：这是"无法查询"，不是"没有数据"，
        //     日志是排查"某个调用方漏传类型"的唯一线索（本层不抛异常，调用方只用来回显数字）。
        if (bizType == null || bizType.isBlank()) {
            log.warn("查询点赞数缺少 bizType（bizType 必传），已返回空 Map 而不猜默认类型：bizIds={}", bizIds);
            return CollUtils.emptyMap();
        }
        // Set 的成员数是实时点赞数。通知 ZSet 中的条目会在 RabbitMQ 确认后移除。
        //
        //   为什么是 SCARD 而不是 SMEMBERS（opsForSet().members）：一个热门对象的点赞集合可能有
        //   几十万个成员，SMEMBERS 会把整个集合搬进应用内存，只为数一个数；SCARD 是 O(1) 且不传输成员。
        //
        //   为什么用管道而不是逐个发命令：一次调用查的是一屏（几十个）bizId，逐个 SCARD 就是几十次
        //   RTT；executePipelined 把它们合并成一次往返。这里用的是 Spring Data Redis 现役的
        //   connection.setCommands().sCard(...)（commands() 体系），不是已过时的 StringRedisConnection
        //   那一套；管道结果按命令下发顺序一一对应。
        List<Long> queryIds = new ArrayList<>(bizIds.size());
        List<byte[]> keys = new ArrayList<>(bizIds.size());
        for (Long bizId : bizIds) {
            // 入参里可能有 null（调用方从别处拼来的 id 集合）：必须跳过，否则会拼出
            // likes:set:biz:type:QA:null 这种既查不到、又白占一个管道位的怪 key
            if (bizId == null) {
                continue;
            }
            queryIds.add(bizId);
            // 用模板自己的 key 序列化器（StringRedisTemplate 即 UTF-8），保证与写入路径
            // opsForSet() 序列化出来的 key 逐字节一致 —— 自己 getBytes 一旦将来改了序列化配置，
            // 就会变成"写进去、查不到"。
            keys.add(redisTemplate.getStringSerializer()
                    .serialize(RedisConstants.bizLikedKey(bizType, bizId)));
        }
        if (queryIds.isEmpty()) {
            return CollUtils.emptyMap();
        }
        // 3.一次管道下发全部 SCARD（只取基数，绝不 SMEMBERS）
        List<Object> cards = redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            for (byte[] key : keys) {
                connection.setCommands().sCard(key);
            }
            // 管道里只下命令、不取结果；结果由 executePipelined 关闭管道后按顺序统一返回
            return null;
        });
        Map<Long, Integer> likedTimesMap = new HashMap<>(queryIds.size());
        int resultSize = cards == null ? 0 : Math.min(queryIds.size(), cards.size());
        for (int i = 0; i < resultSize; i++) {
            // 4.基数为 0 的**不放进结果**（保持改造前的口径：查不到不放进结果，调用方按 0 兜底）。
            //   集合不存在时 SCARD 就是 0，正好等于"该对象从没被赞过"——
            //   让"确实是 0"与"查不到"在数据层就分开，上层写 getOrDefault(id, 0) 即可，不必区分两者。
            //   结果条数少于入参数（理论上不该发生）时同样按"查不到"处理，绝不用 0 冒充查到。
            Object card = cards.get(i);
            if (card instanceof Long count && count > 0) {
                likedTimesMap.put(queryIds.get(i), count.intValue());
            }
        }
        // 5.返回结果
        return likedTimesMap;
    }

    @Override
    public void readLikedTimesAndSendMessage(String bizType, int maxBizSize) {
        if (!LikeBizType.NOTIFIABLE.contains(bizType) || maxBizSize <= 0) {
            return;
        }
        String key = RedisConstants.LIKES_TIMES_KEY_PREFIX + bizType;
        String lockKey = key + ":dispatch-lock";
        String token = UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(lockKey, token, Duration.ofSeconds(30)))) {
            return;
        }
        try {
            Set<ZSetOperations.TypedTuple<String>> tuples = redisTemplate.opsForZSet()
                    .rangeWithScores(key, 0, maxBizSize - 1L);
            if (CollUtils.isEmpty(tuples)) {
                return;
            }

            List<LikedTimesDTO> updates = new ArrayList<>(tuples.size());
            List<String> ackArgs = new ArrayList<>(tuples.size() * 2 + 1);
            ackArgs.add(token);
            for (ZSetOperations.TypedTuple<String> tuple : tuples) {
                String bizId = tuple.getValue();
                Double likedTimes = tuple.getScore();
                if (bizId == null || likedTimes == null) {
                    continue;
                }
                updates.add(LikedTimesDTO.of(Long.valueOf(bizId), likedTimes.intValue()));
                ackArgs.add(bizId);
                ackArgs.add(likedTimes.toString());
            }
            if (!updates.isEmpty()) {
                publishLikedTimes(updates);
                // 只移除已投递的计数，发送期间产生的新计数留给下一轮。
                redisTemplate.execute(ACK_NOTIFICATIONS, List.of(key, lockKey), ackArgs.toArray(String[]::new));
            }
        } finally {
            redisTemplate.execute(RELEASE_NOTIFICATION_LOCK, List.of(lockKey), token);
        }
    }

    private void publishLikedTimes(List<LikedTimesDTO> updates) {
        CorrelationData correlation = new CorrelationData(UUID.randomUUID().toString());
        var message = MessageBuilder.withPayload(updates)
                .setHeader(REQUEST_ID_HEADER, RequestIdUtil.getOrCreate())
                .setHeader(AmqpHeaders.PUBLISH_CONFIRM_CORRELATION, correlation)
                .build();
        if (!streamBridge.send(MqConstants.Binding.LIKE_RECORD_OUT, message)) {
            throw new IllegalStateException("点赞消息未能提交发送");
        }
        try {
            if (!correlation.getFuture().get(5, TimeUnit.SECONDS).ack() || correlation.getReturned() != null) {
                throw new IllegalStateException("RabbitMQ 未接收或未能路由点赞消息");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待点赞消息确认被中断", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("等待 RabbitMQ 确认点赞消息失败", e);
        }
    }

    /**
     * 通过 Lua 原子修改点赞集合，并按需更新 QA 待通知队列。
     *
     * @return true 表示集合确实发生变化；重复点赞或重复取消返回 false
     */
    private boolean mutateLike(LikeRecordFormDTO recordDTO) {
        Long userId = UserContext.getUser();
        if (userId == null) {
            return false;
        }
        String bizType = recordDTO.getBizType();
        boolean queueCount = LikeBizType.NOTIFIABLE.contains(bizType);
        Long changed = redisTemplate.execute(
                LIKE_MUTATION_SCRIPT,
                List.of(
                        RedisConstants.bizLikedKey(bizType, recordDTO.getBizId()),
                        RedisConstants.LIKES_TIMES_KEY_PREFIX + bizType),
                Boolean.TRUE.equals(recordDTO.getLiked()) ? "1" : "0",
                userId.toString(),
                queueCount ? "1" : "0",
                recordDTO.getBizId().toString());
        return changed != null && changed == 1L;
    }
}
