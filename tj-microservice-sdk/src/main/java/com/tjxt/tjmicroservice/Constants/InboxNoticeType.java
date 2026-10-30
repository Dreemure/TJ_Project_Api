package com.tjxt.tjmicroservice.Constants;

/**
 * 站内通知类型（跨服务契约值）。
 *
 * <p><b>为什么放在 SDK</b>：取值必须与 tj-message 的 {@code NoticeType} 枚举
 * （{@code com.tjxt.messageservice.Enums.NoticeType}）逐字一致 —— 它决定
 * {@code user_inbox.type} 落什么值，以及前端 {@code myMessage.vue} 的标签页怎么归类。
 * 但 {@code NoticeType} 在 {@code message-service} 模块里，其它服务（如 tj-remark）
 * 引用不到，所以这里放一份**编译期常量**作为跨服务的契约面。</p>
 *
 * <p><b>★ 改动必须同步 {@code NoticeType}</b>：两边漂移不会报错，
 * 只会让通知落到错误的分类里（前端标签页看不到、或归类错）。</p>
 *
 * <p>与 {@link LikeBizType} 的关系：{@code LikeBizType} 是"点赞的业务对象类型"
 * （NOTE/QA/COURSE，用于 Redis key 分桶）；本类是"通知的分类"（落 {@code user_inbox.type}）。
 * 两者数值上对 NOTE/QA 恰好一致，但**语义不同、不要互相替换**。</p>
 */
public final class InboxNoticeType {

    /** 系统通知 */
    public static final int SYSTEM = 0;

    /** 笔记通知（"有人赞了你的笔记"等） */
    public static final int NOTE = 1;

    /** 问答通知（"有人赞了你的回答"等） */
    public static final int QA = 2;

    /** 其它通知 */
    public static final int OTHER = 3;

    /** 私信 */
    public static final int PRIVATE_MESSAGE = 4;

    /**
     * 把"点赞的业务类型"翻译成"通知类型"。
     *
     * <p>两者数值恰好相同（{@code LikeBizType.NOTE="NOTE"} ↔ {@code NOTE=1}），
     * 但**不能直接强转**：一个是字符串枚举、一个是数字，且 {@code COURSE} 没有对应的通知类型。
     * 这里显式映射，未知类型返回 {@link #OTHER}（宁可归到"其它"也不猜）。</p>
     *
     * @param likeBizType 取值见 {@link LikeBizType}
     * @return 通知类型；无法映射时返回 {@link #OTHER}
     */
    public static int fromLikeBizType(String likeBizType) {
        if (LikeBizType.NOTE.equals(likeBizType)) {
            return NOTE;
        }
        if (LikeBizType.QA.equals(likeBizType)) {
            return QA;
        }
        return OTHER;
    }

    /** 工具类，禁止实例化 */
    private InboxNoticeType() {
    }
}
