package com.tjxt.tjremark.Service.Impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjremark.Constants.RedisConstants;
import com.tjxt.tjremark.Entity.LikedRecord;
import com.tjxt.tjremark.Mapper.LikedRecordMapper;
import com.tjxt.tjremark.Model.Dto.LikeRecordFormDTO;
import com.tjxt.tjremark.Service.ILikedRecordService;
import com.tjxt.tjmicroservice.Model.Dto.Remark.LikedTimesDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * <p>
 * 点赞记录表 服务实现类（Redis 版，**当前生效的主实现**）
 * </p>
 *
 * <p><b>两个实现类怎么二选一（照老代码的结论）</b>：老项目<b>没有</b>用
 * {@code @ConditionalOnProperty} / {@code @Primary} 来切换，而是直接在
 * {@code LikedRecordServiceImpl}（DB 版）上把 {@code @Service} <b>注释掉</b>，
 * 只给本类加 {@code @Service}。也就是说：<b>运行时只有一个 {@code ILikedRecordService} Bean，
 * 就是本类</b>；DB 版是"备胎源码"，保留是为了对照学习与将来切换。
 * 新项目完全照搬这个选择（把注释也一并保留），不做现代化改造 ——
 * 一旦改成条件装配，就同时出现了"两个实现"和"开关配置"，比注释更容易出错。</p>
 *
 * <p><b>为什么生产环境选 Redis 版</b>：点赞是典型的"写多读多、可容忍极小概率不一致"的场景。
 * 每次点赞写 DB 会带来行锁与写放大（热门回答会被高频点赞），而 Redis 用
 * {@code SADD/SREM} 天然幂等，再靠定时任务把点赞数批量落库/通知，主流程只有一个 Redis 命令。</p>
 *
 * @author 虎哥
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LikedRecordServiceRedisImpl extends ServiceImpl<LikedRecordMapper, LikedRecord>
        implements ILikedRecordService {

    /** 消息发送助手（SCSt 版，Bean 由 tj-common 的 MqConfig 自动装配；老项目是 RabbitMqHelper） */
    private final StreamMqHelper mqHelper;

    private final StringRedisTemplate redisTemplate;

    @Override
    public void addLikeRecord(LikeRecordFormDTO recordDTO) {
        // 1.基于前端的参数，判断是执行点赞还是取消点赞
        boolean success = recordDTO.getLiked() ? like(recordDTO) : unlike(recordDTO);
        // 2.判断是否执行成功，如果失败，则直接结束
        //    （SADD/SREM 的返回值就是"是否真的改变了集合"，因此重复点赞、重复取消都不会走到下面）
        if (!success) {
            return;
        }
        // 3.如果执行成功，统计点赞总数（Set 的基数就是点赞人数）
        Long likedTimes = redisTemplate.opsForSet()
                .size(RedisConstants.LIKES_BIZ_KEY_PREFIX + recordDTO.getBizId());
        if (likedTimes == null) {
            return;
        }
        // 4.缓存点赞总数到 Redis 的 ZSet（score = 点赞数）。
        //    注意这里是"写缓存"，不是发消息：发消息由 readLikedTimesAndSendMessage 批量做，
        //    这样一次点赞不会产生一条 MQ 消息（热门对象每秒可能几十次点赞）。
        redisTemplate.opsForZSet().add(
                RedisConstants.LIKES_TIMES_KEY_PREFIX + recordDTO.getBizType(),
                recordDTO.getBizId().toString(),
                likedTimes
        );
    }

    @Override
    public Set<Long> isBizLiked(List<Long> bizIds) {
        // 1.获取登录用户id（HTTP 链路来自网关透传的 user-info 头，
        //   gRPC 链路来自 UserRelayServerInterceptor，两者都写的是 tj-common 的 UserContext）
        Long userId = UserContext.getUser();
        // 2.取不到用户或入参为空时直接返回空集合：
        //   - 取不到用户说明这条链路没有身份（未登录 / 未经网关直连），"谁点过赞"无从谈起；
        //   - 这里必须降级而不是抛错，理由见接口注释（调用方只用来回显一个图标）。
        if (userId == null || CollUtils.isEmpty(bizIds)) {
            return CollUtils.emptySet();
        }
        // 3.逐个判断"当前用户是否在该业务对象的点赞集合里"
        //   【与老项目的一处有意差异】老项目用 executePipelined + StringRedisConnection.sIsMember
        //   做管道批处理；新项目的 Spring Data Redis 里这层连接 API 已过时
        //   （同样的处理见 tj-promotion 的 CouponServiceImpl：那里也把 executePipelined 换成了等价写法）。
        //   批量大小只有一屏数据（几十个 bizId），管道省下的是几十次 RTT 的量级，
        //   换来的是"用了过时 API、以后升级 Redis 客户端要再改一次"，不划算。
        Set<Long> likedBizIds = new HashSet<>(bizIds.size());
        for (Long bizId : bizIds) {
            if (bizId == null) {
                continue;
            }
            Boolean member = redisTemplate.opsForSet()
                    .isMember(RedisConstants.LIKES_BIZ_KEY_PREFIX + bizId, userId.toString());
            if (Boolean.TRUE.equals(member)) {
                likedBizIds.add(bizId);
            }
        }
        // 4.返回结果
        return likedBizIds;
    }

    @Override
    public void readLikedTimesAndSendMessage(String bizType, int maxBizSize) {
        // 1.读取并移除Redis中缓存的点赞总数
        //    用 popMin 而不是 range+remove：POPMIN 是原子操作，多个实例同时跑这个任务时，
        //    同一条数据只会被其中一个实例取走，不会重复通知业务方。
        String key = RedisConstants.LIKES_TIMES_KEY_PREFIX + bizType;
        Set<ZSetOperations.TypedTuple<String>> tuples = redisTemplate.opsForZSet().popMin(key, maxBizSize);
        if (CollUtils.isEmpty(tuples)) {
            return;
        }
        // 2.数据转换
        List<LikedTimesDTO> list = new ArrayList<>(tuples.size());
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            String bizId = tuple.getValue();
            Double likedTimes = tuple.getScore();
            if (bizId == null || likedTimes == null) {
                continue;
            }
            list.add(LikedTimesDTO.of(Long.valueOf(bizId), likedTimes.intValue()));
        }
        if (list.isEmpty()) {
            return;
        }
        // 3.发送MQ消息
        //    【与老项目的关键差异】老项目是 mqHelper.send(交换机, routingKey, 消息体)，
        //    routingKey 由代码用 StringUtils.format("{}.times.changed", bizType) 拼出来，
        //    所以同一个方法能分别发 QA.times.changed 与 NOTE.times.changed。
        //    新项目是纯 Spring Cloud Stream：**一个绑定名唯一确定一组 (destination, routingKey)**，
        //    key 写在 docker/nacos/remark-service.yaml 里，代码里不再传 key。
        //    因此调用方（LikedTimesCheckJob）必须只传"该绑定 key 对得上的 bizType"，
        //    否则会把 NOTE 的点赞数当成回答的点赞数写进 tj-learning 的 interaction_reply。
        mqHelper.send(MqConstants.Binding.LIKE_RECORD_OUT, list);
    }

    /**
     * 取消点赞：把当前用户从该业务对象的点赞集合里移除。
     *
     * @return true 表示确实移除了一条（即本次调用真的取消了点赞）
     */
    private boolean unlike(LikeRecordFormDTO recordDTO) {
        // 1.获取用户id
        Long userId = UserContext.getUser();
        if (userId == null) {
            return false;
        }
        // 2.获取Key
        String key = RedisConstants.LIKES_BIZ_KEY_PREFIX + recordDTO.getBizId();
        // 3.执行SREM命令
        Long result = redisTemplate.opsForSet().remove(key, userId.toString());
        return result != null && result > 0;
    }

    /**
     * 点赞：把当前用户加入该业务对象的点赞集合。
     *
     * @return true 表示新增了一条（即本次调用真的点了赞；重复点赞返回 false）
     */
    private boolean like(LikeRecordFormDTO recordDTO) {
        // 1.获取用户id
        Long userId = UserContext.getUser();
        if (userId == null) {
            return false;
        }
        // 2.获取Key
        String key = RedisConstants.LIKES_BIZ_KEY_PREFIX + recordDTO.getBizId();
        // 3.执行SADD命令（Set 天然去重，返回值就是"新增了几个"，所以重复点赞返回 0）
        Long result = redisTemplate.opsForSet().add(key, userId.toString());
        return result != null && result > 0;
    }
}
