package com.tjxt.tjmicroservice.Constants;

/**
 * 站内通知的跳转类型，须与前端 BIZ_ROUTE 同步。
 * <p>NOTE 点赞可跳到 LEARNING；学习落点以 bizId 表示课程、bizExt 表示可选小节。
 * <p>跳转类型与点赞业务类型语义不同，不能互换。
 */
public final class InboxJumpType {

    /** 问答：跳到问答详情页（bizId = 问题 id） */
    public static final String QA = "QA";

    /** 课程：跳到课程详情页（bizId = 课程 id） */
    public static final String COURSE = "COURSE";

    /**
     * 学习页：跳到课程播放页（bizId = 课程 id，bizExt = 小节 id）。
     *
     * <p>"笔记被赞"用它而不是 {@code NOTE}：笔记没有独立的前端路由，
     * 直接拿笔记 id 去跳 {@code /learning?id=} 会被当成课程 id，落到**另一个课程**上。</p>
     */
    public static final String LEARNING = "LEARNING";

    /**
     * 考试批阅详情：跳到「我的考试」记录详情页（bizId = 考试记录 id，bizExt = 可选课程 id）。
     */
    public static final String EXAM = "EXAM";

    /**
     * 订单详情：跳到「我的订单」详情页（bizId = 订单 id）。
     */
    public static final String ORDER = "ORDER";

    /** 工具类，禁止实例化 */
    private InboxJumpType() {
    }
}
