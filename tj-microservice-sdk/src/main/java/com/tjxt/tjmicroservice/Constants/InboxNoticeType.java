package com.tjxt.tjmicroservice.Constants;

/**
 * 跨服务的站内通知分类，取值须与 message-service 的 NoticeType 及前端一致。
 * <p>它决定消息分类，不等同于点赞的对象类型。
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
