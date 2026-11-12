package com.tjxt.tjmicroservice.Constants;

import java.util.List;

/**
 * 跨服务点赞类型，前端、remark 与 learning 必须保持一致。
 * <p>同时参与点赞集合和增量队列的分桶；新增类型时检查查询及消费端。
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
     * 需要投递点赞数变化通知的类型，仅包含已有消费端的 QA。
     * <p>NOTE 使用实时 SCARD 查询，不写无人消费的增量队列。
     */
    public static final List<String> NOTIFIABLE = List.of(QA);

    /** 工具类，禁止实例化 */
    private LikeBizType() {
    }
}
