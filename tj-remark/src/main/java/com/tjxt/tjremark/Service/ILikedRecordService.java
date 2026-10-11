package com.tjxt.tjremark.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjremark.Entity.LikedRecord;
import com.tjxt.tjremark.Model.Dto.LikeRecordFormDTO;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <p>
 * 点赞记录表 服务类
 * </p>
 *
 * <p>四个方法对应四条链路，缺一不可：</p>
 * <ul>
 *   <li>{@link #addLikeRecord}：写点赞（HTTP，来自 {@code /v2/likes}）；</li>
 *   <li>{@link #isBizLiked(List, String)}：读"我点过哪些"
 *       （HTTP {@code /v2/likes/list} 与 gRPC {@code RemarkService.IsBizLiked} 都按类型查）；</li>
 *   <li>{@link #getLikedTimes(Collection, String)}：读"某对象一共有多少人赞过"
 *       （gRPC {@code RemarkService.GetLikedTimes}）；</li>
 *   <li>{@link #readLikedTimesAndSendMessage}：把点赞数变化通知业务方（PowerJob 定时任务调用）。</li>
 * </ul>
 *
 * <p><b>为什么接口 extends {@code IService<LikedRecord>}</b>：与老项目一致，
 * 便于实现类直接复用 MyBatis-Plus 的 {@code lambdaQuery()/save()/remove()}。
 * 注意包名是 {@code com.baomidou.mybatisplus.spring.service.IService}（spring-boot4 starter 的新包），
 * <b>不是</b>老项目的 {@code com.baomidou.mybatisplus.extension.service.IService} ——
 * 后者在新项目里不存在，照抄老代码的 import 会编译不过。与 tj-user 的用法一致。</p>
 *
 * @author 虎哥
 */
public interface ILikedRecordService extends IService<LikedRecord> {

    /**
     * 点赞或取消点赞。
     *
     * @param recordDTO 点赞表单（bizId / bizType / liked）
     */
    void addLikeRecord(LikeRecordFormDTO recordDTO);

    /**
     * 批量查询：给定业务id中，当前登录用户在<b>指定业务类型</b>下点过赞的那些。
     *
     * <p><b>用户身份从上下文取，不从参数传</b>：这是本服务同时被 HTTP（网关透传的
     * {@code user-info} 头，由 {@code UserContextFilter} 解析）与 gRPC（{@code UserRelayServerInterceptor}
     * 解析 Metadata）两条链路调用的关键 —— 两条链路都会把 userId 写进 tj-common 的
     * {@code UserContext}，因此这里统一用 {@code UserContext.getUser()} 就够了，
     * 路由到哪种实现都不用改。</p>
     *
     * <p><b>取不到用户时返回空集合而不是抛错</b>：调用方（如 tj-learning 的回答列表）
     * 只是用点赞状态回显一个图标，未登录/上下文丢失时降级为"都没点赞"是合理的；
     * 抛异常会让整条商品/回答列表查询失败，代价远大于收益。</p>
     *
     * <p><b>★ bizType 是必传参数</b>：点赞集合按业务类型分桶
     * （{@code likes:set:biz:type:{bizType}:{bizId}}），同一个 {@code bizId} 在 QA 与 NOTE 下
     * 是两条互不相干的点赞记录，不带类型去查就会把两者混为一谈 ——
     * 只要某个笔记 id 恰好等于某个问题 id，就会误亮点赞状态（{@code GET /v2/likes/list} 的原始 bug）。</p>
     *
     * <p><b>★ bizType 为 null / 空白时返回空集合，并打一条 warn 日志</b>（两个实现类行为一致）。
     * 这是刻意的选择：本方法<b>不提供"不过滤"语义</b>，因为"不分类查"正是那个 bug 本身。
     * 返回空的最坏后果是"图标不亮"，而"不分类查"的后果是把<b>别人的</b>赞当成你的 ——
     * 宁可少返回，也不返回错数据。同理这里不抛异常：调用方只用来回显图标，
     * 抛错会把整个列表查询带崩。</p>
     *
     * @param bizIds  待判断的业务id列表
     * @param bizType 业务类型（取值见 SDK 的 {@code LikeBizType}：{@code QA} / {@code NOTE}），<b>必传</b>
     * @return 当前用户已点赞的业务id集合；未登录、入参为空或 bizType 缺失时返回空集合
     */
    Set<Long> isBizLiked(List<Long> bizIds, String bizType);

    /**
     * 批量查询业务对象的点赞数（<b>总数</b>，与"哪个用户点的"无关）。
     *
     * <p><b>为什么返回 {@code Map<Long, Integer>} 而不是 {@code List<LikedTimesDTO>}</b>：
     * 调用方（gRPC 服务端 → tj-learning）拿到结果后固定是"按 bizId 逐条填 VO"，
     * Map 的取值是 O(1)；而且"键不存在 = 查不到"与"查不到就不返回"的契约天然对齐，
     * 上层写 {@code getOrDefault(id, 0)} 即完成兜底，不需要再自己转一次集合。</p>
     *
     * <p><b>数据源：点赞用户集合的基数（SCARD），不是那个"待通知的增量队列"</b>：
     * Redis 版查的是 {@code likes:set:biz:type:{bizType}:{bizId}} 的 {@code SCARD} ——
     * 这个集合是永久且权威的（由 SADD/SREM 维护），基数就是当前真实点赞数，QA / NOTE 通用。
     * <b>不能</b>拿 {@code likes:times:type:{bizType}} 那个 ZSet 当查询源：它是
     * {@code readLikedTimesAndSendMessage} 用 {@code ZPOPMIN} 批量取走（取走即删）的待通知队列，
     * 已通知过的对象在里面必然消失，查到的是 0。DB 版则是对 {@code liked_record} 做
     * {@code GROUP BY biz_id} 的 {@code count(*)}；两者语义一致 —— 都返回"当前真实点赞数"，
     * 都不是读那个增量队列。</p>
     *
     * <p><b>为什么必须有 bizType</b>：点赞集合与点赞记录都是按业务类型分桶的
     * （{@code likes:set:biz:type:{bizType}:{bizId}} / {@code liked_record.biz_type}），
     * QA 的 5 与 NOTE 的 5 是两回事。
     * bizType 为空/空白时<b>返回空 Map 并打一条 warn 日志</b>，不做任何默认值猜测 ——
     * 猜错类型会返回<b>别人的</b>点赞数（错误数据），比返回空（调用方按 0 展示）严重得多。</p>
     *
     * <p><b>查不到的 bizId 不放进结果</b>（不是填 0）：让"确实为 0"与"查不到"在数据层就分开，
     * 上层按 0 兜底即可，不必区分两者。Redis 版的 SCARD 为 0（集合不存在）
     * 与 DB 版的聚合行缺失，都按"不放进结果"处理。</p>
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
