package com.tjxt.tjmicroservice.Model.Dto.Learning;

import lombok.Data;

/**
 * 业务内容的作者与课程归属。
 * <p>userId=0 表示未找到作者，courseId=0 表示无课程落点，通知方据此跳过或取消跳转。
 */
@Data
public class BizOwnerDTO {

    /** 作者用户id；0 = 查不到作者（调用方据此跳过通知） */
    private Long userId;

    /** 内容所属课程id；0 = 未知 / 不适用（QA 没有课程归属，调用方据此不设置跳转目标） */
    private Long courseId;

    /**
     * 内容所属**小节id**；0 = 未知 / 不适用。
     *
     * <p>为什么要第三个值：学习页的契约是 {@code /learning?id=<课程id>&sectionId=<小节id>}，
     * 只给课程 id 会落到学习页的默认位置（用户最近看的那一节），
     * 而"笔记被赞"这条通知应当**直接定位到那条笔记所在的小节**。
     * 两个值都来自同一行 {@code note} 数据，一次 RPC 一起带回来。</p>
     *
     * <p>0 的处理：调用方退化成"只给课程"（仍可跳，只是不精确），不因为缺小节就不跳。</p>
     */
    private Long sectionId;

    /**
     * 用调用方提供的数据创建业务归属。
     */
    public BizOwnerDTO() {
    }

    /**
     * 兼容旧调用：不带小节（等价于 sectionId = 0）
     *
     * @param userId 用户ID
     * @param courseId 课程ID
     */
    public BizOwnerDTO(Long userId, Long courseId) {
        this(userId, courseId, 0L);
    }

    /**
     * 用调用方提供的数据创建业务归属。
     *
     * @param userId 用户ID
     * @param courseId 课程ID
     * @param sectionId 小节ID
     */
    public BizOwnerDTO(Long userId, Long courseId, Long sectionId) {
        this.userId = userId;
        this.courseId = courseId;
        this.sectionId = sectionId;
    }
}
