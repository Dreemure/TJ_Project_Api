package com.tjxt.tjlearning.Service.Impl;

import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.AsyncTasks;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjlearning.Entity.InteractionQuestion;
import com.tjxt.tjlearning.Entity.InteractionReply;
import com.tjxt.tjlearning.Enums.QuestionStatus;
import com.tjxt.tjlearning.Mapper.InteractionReplyMapper;
import com.tjxt.tjlearning.Model.Dto.ReplyDTO;
import com.tjxt.tjlearning.Model.Query.ReplyPageQuery;
import com.tjxt.tjlearning.Model.Vo.ReplyVO;
import com.tjxt.tjlearning.Service.IInteractionQuestionService;
import com.tjxt.tjlearning.Service.IInteractionReplyService;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjmicroservice.Client.RemarkGrpcClient;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Constants.LikeBizType;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.tjxt.tjcommon.Constants.Constant.DATA_FIELD_NAME_CREATE_TIME;
import static com.tjxt.tjcommon.Constants.Constant.DATA_FIELD_NAME_LIKED_TIME;

/**
 * <p>
 * 互动问题的回答或评论 服务实现类
 * </p>
 */
@Slf4j
@Service
public class InteractionReplyServiceImpl extends ServiceImpl<InteractionReplyMapper, InteractionReply> implements IInteractionReplyService {

    private final IInteractionQuestionService questionService;
    private final UserGrpcClient userClient;
    private final RemarkGrpcClient remarkClient;
    private final StreamMqHelper mqHelper;

    /** 投递站内通知（"有人回答了你的问题"），message-api 自动装配 */
    private final MessageGrpcClient messageClient;

    /** 虚拟线程执行器：承载分页聚合时的多服务并发扇出 */
    private final Executor virtualThreadExecutor;

    public InteractionReplyServiceImpl(
            IInteractionQuestionService questionService,
            UserGrpcClient userClient,
            RemarkGrpcClient remarkClient,
            StreamMqHelper mqHelper,
            MessageGrpcClient messageClient,
            @Qualifier("virtualThreadExecutor") Executor virtualThreadExecutor) {
        this.questionService = questionService;
        this.userClient = userClient;
        this.remarkClient = remarkClient;
        this.mqHelper = mqHelper;
        this.messageClient = messageClient;
        this.virtualThreadExecutor = virtualThreadExecutor;
    }

    @Override
    @Transactional
    public void saveReply(ReplyDTO replyDTO) {
        // 1.获取登录用户
        Long userId = UserContext.getUser();
        // 2.新增回答
        InteractionReply reply = BeanUtils.toBean(replyDTO, InteractionReply.class);
        reply.setUserId(userId);
        save(reply);
        // 3.累加评论数或者累加回答数
        // 3.1.判断当前回复的类型是否是回答
        boolean isAnswer = replyDTO.getAnswerId() == null;
        if (!isAnswer) {
            // 3.2.是评论，则需要更新上级回答的评论数量
            lambdaUpdate()
                    .setSql("reply_times = reply_times + 1")
                    .eq(InteractionReply::getId, replyDTO.getAnswerId())
                    .update();
        }
        // 3.3.尝试更新问题表中的状态、 最近一次回答、回答数量
        questionService.lambdaUpdate()
                .set(isAnswer, InteractionQuestion::getLatestAnswerId, reply.getAnswerId())
                .setSql(isAnswer, "answer_times = answer_times + 1")
                .set(replyDTO.getIsStudent(), InteractionQuestion::getStatus, QuestionStatus.UN_CHECK.getValue())
                .eq(InteractionQuestion::getId, replyDTO.getQuestionId())
                .update();

        // 4.★ 站内通知（best-effort）：
        //   - 回答（answerId == null）：通知提问者"收到新的回答"；
        //   - 评论/回复（answerId != null）：若指定了有效的 targetUserId 且不是自己回复自己，通知被回复人"收到新的评论回复"。
        //   放在积分累加之前 —— 通知是附加动作，失败也不影响积分这条主链路（见方法注释）。
        if (isAnswer) {
            notifyQuestionOwner(replyDTO.getQuestionId(), userId);
        } else {
            notifyReplyTarget(replyDTO.getQuestionId(), replyDTO.getTargetUserId(), userId);
        }
        // 5.尝试累加积分
        if(replyDTO.getIsStudent()) {
            // 学生才需要累加积分
            // 消息体是 userId：消费端 LearningPointsConsumer#listenWriteReplyMessage 把它当作用户id用
            mqHelper.send(
                    MqConstants.Binding.WRITE_REPLY_OUT,
                    userId);
        }
    }

    /**
     * 通知提问者"有人回答了你的问题"（best-effort）。
     *
     * <p><b>为什么整段 try/catch 且只打 warn</b>：回答是主流程（用户点一下必须成功），
     * 通知是附加价值。跨服务调用会因为网络抖动、message 未起、Nacos 解析失败等原因失败，
     * 任何一个失败都不该让"发回答"报错 —— 那等于把附加功能变成了回答的单点故障。
     * 与 tj-remark 的点赞通知是同一套约定。</p>
     *
     * <p><b>为什么自己回答自己的问题要跳过</b>：给自己发"有人回答了你的问题"是骚扰。</p>
     */
    private void notifyQuestionOwner(Long questionId, Long answererId) {
        try {
            if (questionId == null || answererId == null) {
                return;
            }
            InteractionQuestion question = questionService.getById(questionId);
            if (question == null) {
                return;
            }
            Long ownerId = question.getUserId();
            if (ownerId == null || ownerId <= 0 || ownerId.equals(answererId)) {
                return;
            }
            runAfterCommit(() -> {
                try {
                    messageClient.createInboxNoticeAsync(
                            ownerId,
                            // 分类与跳转目标解耦：分类决定消息归到前端哪个标签页，目标决定点进去去哪
                            InboxNoticeType.QA,
                            "收到新的回答",
                            "有人回答了你的问题，点击查看",
                            questionId,
                            InboxJumpType.QA,
                            // QA 落点只需要问题 id，不需要附加参数
                            null);
                } catch (Exception e) {
                    log.warn("投递回答站内通知失败（不影响回答本身）：questionId={}, answererId={}",
                            questionId, answererId, e);
                }
            });
        } catch (Exception e) {
            log.warn("投递回答站内通知失败（不影响回答本身）：questionId={}, answererId={}",
                    questionId, answererId, e);
        }
    }

    /**
     * 通知被回复人"有人回复了你的内容"（best-effort）。
     *
     * <p>只在评论/回复（{@code answerId != null}）且指定了有效的 {@code targetUserId}（&gt; 0）
     * 且不是自己回复自己时投递；事务提交后再触发异步 gRPC，任何异常仅记 warn 不影响主流程。</p>
     */
    private void notifyReplyTarget(Long questionId, Long targetUserId, Long replierId) {
        try {
            if (questionId == null || replierId == null || targetUserId == null
                    || targetUserId <= 0 || targetUserId.equals(replierId)) {
                return;
            }
            runAfterCommit(() -> {
                try {
                    messageClient.createInboxNoticeAsync(
                            targetUserId,
                            InboxNoticeType.QA,
                            "收到新的评论回复",
                            "有人回复了你的内容，点击查看",
                            questionId,
                            InboxJumpType.QA,
                            null);
                } catch (Exception e) {
                    log.warn("投递评论回复站内通知失败（不影响评论本身）：questionId={}, targetUserId={}, replierId={}",
                            questionId, targetUserId, replierId, e);
                }
            });
        } catch (Exception e) {
            log.warn("投递评论回复站内通知失败（不影响评论本身）：questionId={}, targetUserId={}, replierId={}",
                    questionId, targetUserId, replierId, e);
        }
    }

    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    @Override
    public PageDTO<ReplyVO> queryReplyPage(ReplyPageQuery query, boolean forAdmin) {
        // 1.问题id和回答id至少要有一个，先做参数判断
        Long questionId = query.getQuestionId();
        Long answerId = query.getAnswerId();
        if (questionId == null && answerId == null) {
            throw new BadRequestException("问题或回答id不能都为空");
        }
        // 标记当前是查询问题下的回答
        boolean isQueryAnswer = questionId != null;
        // 2.分页查询reply
        Page<InteractionReply> page = lambdaQuery()
                .eq(isQueryAnswer, InteractionReply::getQuestionId, questionId)
                .eq(InteractionReply::getAnswerId, isQueryAnswer ? 0L : answerId)
                .eq(!forAdmin, InteractionReply::getHidden, false)
                .page(query.toMpPage( // 先根据点赞数排序，点赞数相同，再按照创建时间排序
                        OrderItem.desc(DATA_FIELD_NAME_LIKED_TIME),
                        OrderItem.asc(DATA_FIELD_NAME_CREATE_TIME)
                ));
        List<InteractionReply> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }
        // 3.数据处理，需要查询：提问者信息、回复目标信息、当前用户是否点赞
        Set<Long> userIds = new HashSet<>();
        Set<Long> answerIds = new HashSet<>();
        Set<Long> targetReplyIds = new HashSet<>();
        // 3.1.获取提问者id 、回复的目标id、当前回答或评论id（统计点赞信息）
        for (InteractionReply r : records) {
            if(!r.getAnonymity() || forAdmin) {
                // 非匿名
                userIds.add(r.getUserId());
            }
            targetReplyIds.add(r.getTargetReplyId());
            answerIds.add(r.getId());
        }
        // 3.2.查询目标回复，如果目标回复不是匿名，则需要查询出目标回复的用户信息
        targetReplyIds.remove(0L);
        targetReplyIds.remove(null);
        if(!targetReplyIds.isEmpty()) {
            List<InteractionReply> targetReplies = listByIds(targetReplyIds);
            Set<Long> targetUserIds = targetReplies.stream()
                    .filter(Predicate.not(InteractionReply::getAnonymity).or(r -> forAdmin))
                    .map(InteractionReply::getUserId)
                    .collect(Collectors.toSet());
            userIds.addAll(targetUserIds);
        }
        // 3.3~3.5.并行扇出查询用户、点赞状态与点赞数（三路跨服务 RPC 互不依赖）
        //    ★ 必须带 bizType=QA：回答/评论的赞在 remark 侧是**按类型隔离**存放的
        //    （likes:set:biz:type:{bizType}:{bizId}），且 bizType 是**必传**参数 ——
        //    缺了服务端会返回空结果（刻意不提供"不分类查"的语义，那会把不同类型的同号 id 混在一起判断）。
        //    用 SDK 的 LikeBizType 常量而不是裸字符串：该值必须与前端 POST /remark/v2/likes
        //    传的 bizType 逐字一致（唯一真相源，见 LikeBizType 的类注释）。
        userIds.remove(null);
        answerIds.remove(null);
        CompletableFuture<List<UserDTO>> userFuture = CollUtils.isEmpty(userIds)
                ? CompletableFuture.completedFuture(Collections.emptyList())
                : AsyncTasks.supplyAsync(() -> userClient.queryUserByIds(userIds), virtualThreadExecutor);
        CompletableFuture<Set<Long>> likedFuture = CollUtils.isEmpty(answerIds)
                ? CompletableFuture.completedFuture(Collections.emptySet())
                : AsyncTasks.supplyAsync(() -> remarkClient.isBizLiked(answerIds, LikeBizType.QA), virtualThreadExecutor);
        CompletableFuture<Map<Long, Integer>> likedTimesFuture = CollUtils.isEmpty(answerIds)
                ? CompletableFuture.completedFuture(Collections.emptyMap())
                : AsyncTasks.supplyAsync(() -> remarkClient.getLikedTimes(answerIds, LikeBizType.QA), virtualThreadExecutor);

        AsyncTasks.awaitAll(userFuture, likedFuture, likedTimesFuture);
        List<UserDTO> users = AsyncTasks.await(userFuture);
        Map<Long, UserDTO> userMap = CollUtils.isEmpty(users)
                ? Collections.emptyMap()
                : users.stream().collect(Collectors.toMap(UserDTO::getId, u -> u));
        Set<Long> bizLiked = AsyncTasks.await(likedFuture);
        if (bizLiked == null) {
            bizLiked = Collections.emptySet();
        }
        Map<Long, Integer> likedTimesMap = AsyncTasks.await(likedTimesFuture);
        if (likedTimesMap == null) {
            likedTimesMap = Collections.emptyMap();
        }
        // 4.处理VO
        List<ReplyVO> list = new ArrayList<>(records.size());
        for (InteractionReply r : records) {
            // 4.1.拷贝基础属性
            ReplyVO v = BeanUtils.toBean(r, ReplyVO.class);
            list.add(v);
            // 4.2.回复人信息
            if(!r.getAnonymity() || forAdmin){
                UserDTO userDTO = userMap.get(r.getUserId());
                if (userDTO != null) {
                    v.setUserIcon(userDTO.getIcon());
                    v.setUserName(userDTO.getName());
                    v.setUserType(userDTO.getType());
                }
            }
            // 4.3.如果存在评论的目标，则需要设置目标用户信息
            if(r.getTargetReplyId() != null){
                UserDTO targetUser = userMap.get(r.getTargetUserId());
                if (targetUser != null) {
                    v.setTargetUserName(targetUser.getName());
                }
            }
            // 4.4.点赞状态
            v.setLiked(bizLiked.contains(r.getId()));
            // 4.5.点赞数：★ 数据来源已从"库里的 interaction_reply.liked_times"改为
            //    remark 的 GetLikedTimes（Redis 实时值）。
            //    remark 侧读的是点赞集合 likes:set:biz:type:QA:{bizId} 的基数（SCARD），
            //    精确且与定时通知链路无关。原因：库里的值只由 MQ 异步回写，
            //    有秒级延迟且依赖 remark 侧定时任务被真正调度 —— 用户点完赞刷新页面很可能还是旧数字。
            //    这里显式 set（而不是靠 BeanUtils 的属性拷贝）是为了把兜底写死在出参处：
            //    前端 askDetails.vue 是直接 {{ item.likedTimes }} 渲染的，null 会渲染成空括号。
            //    详见 ReplyVO#likedTimes 与 likedTimesOrZero 的注释。
            v.setLikedTimes(likedTimesOrZero(likedTimesMap.get(r.getId())));
        }
        return new PageDTO<>(page.getTotal(), page.getPages(), list);
    }

    @Override
    @Transactional
    public void hiddenReply(Long id, Boolean hidden) {
        // 1.查询
        InteractionReply old = getById(id);
        if (old == null) {
            return;
        }

        // 2.隐藏回答
        InteractionReply reply = new InteractionReply();
        reply.setId(id);
        reply.setHidden(hidden);
        updateById(reply);

        // 3.隐藏评论，先判断是否是回答，回答才需要隐藏下属评论
        if (old.getAnswerId() != null && old.getAnswerId() != 0) {
            // 3.1.有answerId，说明自己是评论，无需处理
            return;
        }
        // 3.2.没有answerId，说明自己是回答，需要隐藏回答下的评论
        lambdaUpdate()
                .set(InteractionReply::getHidden, hidden)
                .eq(InteractionReply::getAnswerId, id)
                .update();
    }

    @Override
    public ReplyVO queryReplyById(Long id) {
        // 1.根据id查询
        InteractionReply r = getById(id);
        // 2.数据处理，需要查询用户信息、评论目标信息、当前用户是否点赞
        Set<Long> userIds = new HashSet<>();
        // 2.1.获取用户 id
        userIds.add(r.getUserId());
        // 2.2.查询评论目标，如果评论目标不是匿名，则需要查询出目标回复的用户id
        if(r.getTargetReplyId() != null && r.getTargetReplyId() != 0) {
            InteractionReply target = getById(r.getTargetReplyId());
            if(!target.getAnonymity()) {
                userIds.add(target.getUserId());
            }
        }
        // 2.3.查询用户详细
        Map<Long, UserDTO> userMap = new HashMap<>(userIds.size());
        if(!userIds.isEmpty()) {
            List<UserDTO> users = userClient.queryUserByIds(userIds);
            userMap = users.stream().collect(Collectors.toMap(UserDTO::getId, u -> u));
        }
        // 2.4.查询用户点赞状态（同样是 QA：回答与评论共用同一个业务类型，理由见分页方法的同名注释）
        Set<Long> bizLiked = remarkClient.isBizLiked(CollUtils.singletonList(id), LikeBizType.QA);
        // 2.5.查询点赞数（同 QA；与上面共用同一次批量流程的入参，且一样是实时值而不是库里的旧数字）
        Map<Long, Integer> likedTimesMap = remarkClient.getLikedTimes(CollUtils.singletonList(id), LikeBizType.QA);
        // 4.处理VO
        // 4.1.拷贝基础属性
        ReplyVO v = BeanUtils.toBean(r, ReplyVO.class);
        // 4.2.回复人信息
        UserDTO userDTO = userMap.get(r.getUserId());
        if (userDTO != null) {
            v.setUserIcon(userDTO.getIcon());
            v.setUserName(userDTO.getName());
            v.setUserType(userDTO.getType());
        }
        // 4.3.目标用户
        UserDTO targetUser = userMap.get(r.getTargetUserId());
        if (targetUser != null) {
            v.setTargetUserName(targetUser.getName());
        }
        // 4.4.点赞状态
        v.setLiked(bizLiked.contains(id));
        // 4.5.点赞数（同列表接口：来自 GetLikedTimes 的实时值，查不到/降级 → 0，避免前端渲染出"点赞()"）
        v.setLikedTimes(likedTimesOrZero(likedTimesMap.get(id)));
        return v;
    }

    /**
     * 将缺失或降级后的点赞数统一转换为 0，供前端直接展示。
     *
     * @param likedTimes remark 返回的点赞数，可为 null（查不到 / RPC 降级）
     * @return 非空的点赞数（null 视为 0）
     */
    private static Integer likedTimesOrZero(Integer likedTimes) {
        return likedTimes == null ? 0 : likedTimes;
    }
}

