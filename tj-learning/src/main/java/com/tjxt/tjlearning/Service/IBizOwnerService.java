package com.tjxt.tjlearning.Service;

import com.tjxt.tjmicroservice.Model.Dto.Learning.BizOwnerDTO;

/**
 * <p>
 * 业务对象作者查询 服务类
 * </p>
 *
 * <p><b>为什么单独一个服务，而不是塞进 {@code INoteService} 或 {@code IInteractionReplyService}</b>：
 * 它回答的是「<b>这个业务对象是谁的</b>」这一个跨表问题（{@code note} 与 {@code interaction_reply}
 * 是两张互不相干的表），放到任何一边都会让那个服务去反向依赖另一边的实体与 Mapper。
 * 目前它只有一个消费方：{@code LearningGrpcService#getBizOwner}（供 tj-remark 在点赞成功后
 * 找到内容作者、给作者写站内通知）。</p>
 *
 * <p>为什么放 grpc 这一层来做而不是让 remark 直接查库：作者信息属于 learning 的数据边界，
 * 跨服务只能走契约（gRPC），不能跨库读表。</p>
 */
public interface IBizOwnerService {

    /**
     * 查询业务对象（笔记 / 回答）的归属信息：作者用户id + 内容所属课程id。
     *
     * <p><b>★ 查不到返回 0，不抛异常、不返回 null</b>：调用方（tj-remark 的点赞通知）
     * 对"查不到作者"的处理就是"跳过通知" —— 这是一个<b>正常且高频</b>的结果
     * （内容被删了、bizId 传了个不存在的值、有人拿收藏的 COURSE 类型来问），
     * 不是故障。用异常表达它会让调用方被迫用 try/catch 区分"正常查不到"与"真的坏了"，
     * 也会在日志里刷出大量看起来像故障的堆栈。0 就是本契约里"没有作者"的唯一表示。</p>
     *
     * <p><b>为什么要一起返回 courseId</b>：笔记没有独立的前端路由（{@code /learning?id=}
     * 读的是<b>课程 id</b>），"笔记被赞"的通知只能落到 {@code note.course_id} 指向的课程页，
     * 而这个信息只有 learning 侧有。它与 userId 来自同一行 {@code note}，一起查、一起返回，
     * 既省掉一次跨服务往返，也避免两次查询之间数据变化导致的不一致。
     * {@code courseId=0} = 未知/不适用（QA 的回答与提问没有课程归属），调用方据此不设置跳转目标。</p>
     *
     * @param bizId   业务对象id（笔记id / 回答id）
     * @param bizType 业务类型，{@code LikeBizType.NOTE} 或 {@code LikeBizType.QA}，必传
     * @return 归属信息；参数缺失、类型不支持或查不到时返回 {@code userId=0, courseId=0}（永不为 null）
     */
    BizOwnerDTO getBizOwner(Long bizId, String bizType);
}
