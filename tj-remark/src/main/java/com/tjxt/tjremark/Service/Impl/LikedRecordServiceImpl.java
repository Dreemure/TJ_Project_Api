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

import java.util.List;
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
        long likedTimes = lambdaQuery()
                .eq(LikedRecord::getBizId, recordDTO.getBizId())
                .count();
        // 4.发送MQ通知（同 Redis 版：绑定名唯一确定 routingKey，key 在 remark-service.yaml 里）
        mqHelper.send(
                MqConstants.Binding.LIKE_RECORD_OUT,
                LikedTimesDTO.of(recordDTO.getBizId(), (int) likedTimes));
    }

    @Override
    public Set<Long> isBizLiked(List<Long> bizIds) {
        // 1.获取登录用户id（HTTP 与 gRPC 两条链路都写 tj-common 的 UserContext）
        Long userId = UserContext.getUser();
        // 2.取不到用户或入参为空时返回空集合（理由见接口注释：调用方只用来回显图标，不应该因此报错）
        if (userId == null || CollUtils.isEmpty(bizIds)) {
            return CollUtils.emptySet();
        }
        // 3.查询点赞状态
        List<LikedRecord> list = lambdaQuery()
                .in(LikedRecord::getBizId, bizIds)
                .eq(LikedRecord::getUserId, userId)
                .list();
        // 4.返回结果
        return list.stream().map(LikedRecord::getBizId).collect(Collectors.toSet());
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
        return remove(new QueryWrapper<LikedRecord>().lambda()
                .eq(LikedRecord::getUserId, UserContext.getUser())
                .eq(LikedRecord::getBizId, recordDTO.getBizId()));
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
        long count = lambdaQuery()
                .eq(LikedRecord::getUserId, userId)
                .eq(LikedRecord::getBizId, recordDTO.getBizId())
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
