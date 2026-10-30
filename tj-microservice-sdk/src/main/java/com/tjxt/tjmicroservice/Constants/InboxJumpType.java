package com.tjxt.tjmicroservice.Constants;

/**
 * 站内通知的**跳转目标类型**（{@code user_inbox.biz_type} 的取值）。
 *
 * <p><b>与 {@link LikeBizType} 的区别</b>：{@code LikeBizType} 是"点赞这个动作作用在什么对象上"
 * （用于 Redis 的点赞集合分桶）；本类是"点开这条通知要跳到哪一页"。
 * 两者有重合的取值（{@code QA} / {@code COURSE}），但**语义不同、不要互相替换** ——
 * 例如"笔记被赞"的点赞类型是 {@code NOTE}，而跳转类型是 {@code LEARNING}
 * （笔记没有独立路由，只能落到它所属课程的学习页）。</p>
 *
 * <p><b>★ 前端是这份契约的镜像</b>：{@code src/pages/personal/myMessage.vue} 的 {@code BIZ_ROUTE}
 * 按这里的取值决定跳到哪个路由，改一处必须同步另一处 —— 拼错不会报错，只会静默地不跳转。</p>
 *
 * <p><b>各取值前端怎么用</b>：
 * <ul>
 *   <li>{@link #QA} → {@code /ask/askDetails?id=<bizId>}（bizId = 问题 id）；</li>
 *   <li>{@link #COURSE} → {@code /classDetails?id=<bizId>}（bizId = 课程 id）；</li>
 *   <li>{@link #LEARNING} → {@code /learning?id=<bizId>&sectionId=<bizExt>}
 *       （bizId = 课程 id，bizExt = 小节 id，可空）。</li>
 * </ul>
 * {@link #LEARNING} 是 {@code bizExt} 存在的理由：它需要**两个**值才定位得准。</p>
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

    /** 工具类，禁止实例化 */
    private InboxJumpType() {
    }
}
