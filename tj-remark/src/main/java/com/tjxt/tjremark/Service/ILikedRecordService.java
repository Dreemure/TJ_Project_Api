package com.tjxt.tjremark.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjremark.Entity.LikedRecord;
import com.tjxt.tjremark.Model.Dto.LikeRecordFormDTO;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 点赞服务契约；当前使用 Redis 实现，数据库实现仅作学习参考。
 *
 */
public interface ILikedRecordService extends IService<LikedRecord> {

    /**
     * 点赞或取消点赞。
     *
     * @param recordDTO 点赞表单（bizId / bizType / liked）
     */
    void addLikeRecord(LikeRecordFormDTO recordDTO);

    /**
     * 批量查询当前用户已点赞的业务 ID，用户身份取自上下文。
     * <p>bizType 必填；缺少类型或 ID 时返回空集合。
     *
     * @param bizIds  待判断的业务id列表
     * @param bizType 业务类型（取值见 SDK 的 {@code LikeBizType}：{@code QA} / {@code NOTE}），<b>必传</b>
     * @return 当前用户已点赞的业务id集合；未登录、入参为空或 bizType 缺失时返回空集合
     */
    Set<Long> isBizLiked(List<Long> bizIds, String bizType);

    /**
     * 按类型查询点赞集合的实时 SCARD，类型必填。
     * <p>缺失的业务 ID 可不出现在结果中，调用方按 0 兜底。
     *
     * @param bizIds  待查询的业务id列表
     * @param bizType 业务类型（{@code LikeBizType.QA} / {@code LikeBizType.NOTE}），<b>必传</b>
     * @return bizId → 点赞数；查不到的 bizId 不在 Map 里；bizType 为空或入参为空时返回空 Map
     */
    Map<Long, Integer> getLikedTimes(Collection<Long> bizIds, String bizType);

    /**
     * 读取某一业务类型的点赞数增量并发送 MQ 通知业务方。
     *
     * <p><b>只能传 {@code LikeBizType.NOTIFIABLE} 里的类型</b>（当前只有 QA）：一个 SCSt 绑定名
     * （{@code likeRecord-out-0}）只有一条 routingKey（{@code QA.times.changed}），
     * 传别的类型会把它的点赞数当成回答的点赞数发给唯一消费端 —— 消费端按
     * {@code interaction_reply.id} 更新，0 行命中。没有消费端的类型（如 NOTE）也不该调用本方法：
     * 写入侧已不往它的桶里写，调用只会读到空队列。</p>
     *
     * @param bizType    业务类型（取值必须来自 {@code LikeBizType.NOTIFIABLE}）
     * @param maxBizSize 单次最多处理多少个业务对象（防止一轮任务数据量过大）
     */
    void readLikedTimesAndSendMessage(String bizType, int maxBizSize);
}
