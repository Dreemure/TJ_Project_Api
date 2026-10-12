package com.tjxt.tjmicroservice.Model.Dto.Learning;

import lombok.Data;

/**
 * 业务对象（笔记 / 回答）的归属信息：作者是谁、内容挂在哪个课程下。
 *
 * <p><b>为什么不是一个 {@code Long userId}</b>：调用方 tj-remark 拿它做两件事 ——
 * 决定<b>通知发给谁</b>（userId），以及决定<b>点通知跳到哪</b>（courseId）。
 * 笔记没有独立的前端路由（{@code /learning?id=} 读的是课程 id），所以"笔记被赞"这条通知
 * 只能落到笔记所属的课程上；只传 userId 的话，跳转目标就只能拿笔记 id 去当课程 id 用，
 * 结果是跳到错误的课程。两个值来自同一行数据（{@code note}），一次 RPC 一起带回来，
 * 比再开一个"查笔记所属课程"的接口少一次往返，也不会出现两次查询结果不一致。</p>
 *
 * <p><b>★ 0 = 未知 / 不适用</b>（与 {@code GetBizOwnerResponse} 的 proto 契约一致）：
 * {@code userId=0} 表示查不到作者，调用方应跳过通知；{@code courseId=0} 表示
 * 没有课程归属（QA 恒为 0）或查不到，调用方应当<b>不设置跳转目标</b> ——
 * 用 0 去跳转会落到不存在的页面，不如只展示一条纯信息通知。
 * 这里不用 {@code null} 表达"没有"：proto3 的标量字段没有 null，服务端只能传 0，
 * 客户端若把 0 翻译成 null、服务端又可能返回 null，调用方就得同时判两种"空"。</p>
 *
 * <p><b>为什么放在 SDK</b>：它是 learning 与 remark 之间的契约载体（gRPC 客户端返回值），
 * 两边各自定义一份的话，字段一多就会漂移。包名是 {@code Dto.Learning}，
 * 与 SDK 里历史遗留的 {@code Dto.Leanring}（拼写有误，不改动以免影响既有引用）并存。</p>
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

    public BizOwnerDTO() {
    }

    /** 兼容旧调用：不带小节（等价于 sectionId = 0） */
    public BizOwnerDTO(Long userId, Long courseId) {
        this(userId, courseId, 0L);
    }

    public BizOwnerDTO(Long userId, Long courseId, Long sectionId) {
        this.userId = userId;
        this.courseId = courseId;
        this.sectionId = sectionId;
    }
}
