package com.tjxt.tjmicroservice.Constants;

import java.util.List;

/**
 * 点赞业务类型（跨服务契约值，必须与前端 {@code src/api/classDetails.ts} 的 {@code LIKE_BIZ_TYPE} 一致）。
 *
 * <p><b>★ 这是"唯一真相源"，改动必须同步前端</b>：这个字符串会被三处同时使用，
 * 任意一处拼错（大小写、空格）都不会报错，只会静默地"写进去、查不到"：
 * <ol>
 *   <li>前端调 {@code POST /remark/v2/likes} 时放在请求体 {@code bizType} 里；</li>
 *   <li>tj-remark 用它拼 Redis 的点赞集合 key（{@code likes:set:biz:type:{bizType}:{bizId}}）——
 *       点赞态读写与"点赞数"查询（{@code SCARD}）用的都是它；
 *       另外还用它拼"待通知的点赞数增量队列"的 key（{@code likes:times:type:{bizType}}，
 *       <b>那是 ZPOPMIN 消费的队列，不是点赞数存储</b>；且只有 {@link #NOTIFIABLE} 里的类型
 *       才会写这个队列，其余类型的点赞数一律实时查 SCARD）；</li>
 *   <li>tj-learning 用它查"我点过赞吗"（{@code RemarkService.IsBizLiked}）
 *       与"点赞数是多少"（{@code RemarkService.GetLikedTimes}）。</li>
 * </ol>
 * 因此它放在 SDK（被 remark / learning 共同依赖）里，而不是各服务各留一份 ——
 * 以前 tj-remark 的 {@code LikedTimesCheckJob} 与 tj-learning 的 {@code LearningConstants}
 * 各写了一份 {@code "QA"}/{@code "NOTE"}，正是那种会漂移的重复。</p>
 *
 * <p><b>编译期常量</b>：字段都是 {@code static final String}，可直接用在注解里
 * （例如 springdoc 的 {@code @Parameter(example = LikeBizType.QA)}）。</p>
 */
public final class LikeBizType {

    /** 问答：问题 / 回答 / 回复（前端 {@code LIKE_BIZ_TYPE.QA}） */
    public static final String QA = "QA";

    /** 笔记（前端 {@code LIKE_BIZ_TYPE.NOTE}） */
    public static final String NOTE = "NOTE";

    /**
     * 课程：目前只用于<b>收藏</b>（tj-remark 的 {@code CollectRecordServiceImpl} 的"默认业务类型"），
     * 前端 {@code LIKE_BIZ_TYPE} 里没有它。
     *
     * <p>之所以仍然在这里定义：收藏与点赞共用 {@code bizType} 这个字段名，
     * 将来若给课程加点赞数聚合，取值必须与收藏一致，不该再冒出一个新的字面量。</p>
     */
    public static final String COURSE = "COURSE";

    /**
     * <b>全部合法的 bizType</b>（含只用于收藏、没有点赞入口的 {@link #COURSE}）。
     *
     * <p>它的含义是"取值合法性/契约全集"，<b>不是</b>"需要做点赞数通知的类型"。
     * 两者必须分开：一旦拿它当"要通知的清单"去遍历，那些<b>没有消费端</b>的类型也会被塞进
     * {@code likes:times:type:{bizType}} 这个待通知 ZSet，而没人取走 —— key 只增不减、
     * 无界增长（这正是 NOTE 之前的状态）。需要通知的清单见 {@link #NOTIFIABLE}。</p>
     *
     * <p>注意 {@code List.of(...)} 是<b>不可变集合</b>：{@code contains(null)} 会抛
     * {@link NullPointerException}，调用方必须先判空再查。</p>
     */
    public static final List<String> ALL = List.of(QA, NOTE, COURSE);

    /**
     * 需要做「点赞数增量通知」的 bizType —— <b>只有存在消费端的类型才该放进来</b>。
     *
     * <p>为什么只有 {@link #QA}：</p>
     * <ul>
     *   <li><b>QA</b>：回答/评论的点赞数由 tj-learning 的 {@code listenReplyLikedTimesChange}
     *       消费后回写 {@code interaction_reply.liked_times}，是这条 MQ 链路唯一真实的消费端。</li>
     *   <li><b>NOTE</b>：<b>不进来</b>。笔记的实时点赞数走 remark 的 {@code GetLikedTimes}
     *       （读点赞集合 {@code likes:set:biz:type:NOTE:{bizId}} 的 {@code SCARD}），
     *       与这个 ZSet 队列无关，没有任何消费端。放进来只会让它借 QA 的 routingKey
     *       （一个绑定名只能对应一个 routingKey）发出去，被唯一消费端当作
     *       {@code interaction_reply.id} 匹配不到 —— 0 行更新，白跑一趟还让 ZSet 无界增长。</li>
     *   <li><b>COURSE</b>：只用于收藏，既没有点赞入口也没有消费端。</li>
     * </ul>
     *
     * <p>因此两处都要以本清单为准：{@code LikedTimesCheckJob} 只遍历它取队列，
     * {@code LikedRecordServiceRedisImpl#addLikeRecord} 只对里面的类型写队列 ——
     * 写与取的范围必须完全一致，否则要么白写（没人取）、要么取了空桶。</p>
     */
    public static final List<String> NOTIFIABLE = List.of(QA);

    /** 工具类，禁止实例化 */
    private LikeBizType() {
    }
}
