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
     * 查询业务内容的作者和课程归属。
     * <p>查不到或不适用时返回 userId=0、courseId=0 的对象，不返回 null。
     *
     * @param bizId   业务对象id（笔记id / 回答id）
     * @param bizType 业务类型，{@code LikeBizType.NOTE} 或 {@code LikeBizType.QA}，必传
     * @return 归属信息；参数缺失、类型不支持或查不到时返回 {@code userId=0, courseId=0}（永不为 null）
     */
    BizOwnerDTO getBizOwner(Long bizId, String bizType);
}
