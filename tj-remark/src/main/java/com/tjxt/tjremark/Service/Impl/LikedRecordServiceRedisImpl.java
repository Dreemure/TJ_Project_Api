package com.tjxt.tjremark.Service.Impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjremark.Constants.RedisConstants;
import com.tjxt.tjremark.Entity.LikedRecord;
import com.tjxt.tjremark.Mapper.LikedRecordMapper;
import com.tjxt.tjremark.Model.Dto.LikeRecordFormDTO;
import com.tjxt.tjremark.Service.ILikedRecordService;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjmicroservice.Client.LearningGrpcClient;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import com.tjxt.tjmicroservice.Constants.LikeBizType;
import com.tjxt.tjmicroservice.Model.Dto.Learning.BizOwnerDTO;
import com.tjxt.tjmicroservice.Model.Dto.Remark.LikedTimesDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <p>
 * 点赞记录表 服务实现类（Redis 版，**当前生效的主实现**）
 * </p>
 *
 * <p><b>两个实现类怎么二选一（照老代码的结论）</b>：老项目<b>没有</b>用
 * {@code @ConditionalOnProperty} / {@code @Primary} 来切换，而是直接在
 * {@code LikedRecordServiceImpl}（DB 版）上把 {@code @Service} <b>注释掉</b>，
 * 只给本类加 {@code @Service}。也就是说：<b>运行时只有一个 {@code ILikedRecordService} Bean，
 * 就是本类</b>；DB 版是"备胎源码"，保留是为了对照学习与将来切换。
 * 新项目完全照搬这个选择（把注释也一并保留），不做现代化改造 ——
 * 一旦改成条件装配，就同时出现了"两个实现"和"开关配置"，比注释更容易出错。</p>
 *
 * <p><b>为什么生产环境选 Redis 版</b>：点赞是典型的"写多读多、可容忍极小概率不一致"的场景。
 * 每次点赞写 DB 会带来行锁与写放大（热门回答会被高频点赞），而 Redis 用
 * {@code SADD/SREM} 天然幂等，再靠定时任务把点赞数批量落库/通知，主流程只有一个 Redis 命令。</p>
 *
 * <p><b>★ 两个 Redis 结构、两种用途，别混</b>：{@code likes:set:biz:type:{bizType}:{bizId}}（Set）
 * 是<b>点赞事实本身</b>，所有 bizType 都写，{@code SCARD} 就是当前点赞数（查询源）；
 * {@code likes:times:type:{bizType}}（ZSet）是<b>待通知的增量队列</b>，只对
 * {@link LikeBizType#NOTIFIABLE}（当前只有 QA）写入，由定时任务 ZPOPMIN 取走并发 MQ。
 * 没有消费端的类型（NOTE）不写队列：写了没人取，key 只会无界增长。</p>
 *
 * <h3>★ 点赞集合按 bizType 隔离（唯一结构，无兼容分支、无迁移）</h3>
 * <p><b>key 长什么样</b>：{@code likes:set:biz:type:{bizType}:{bizId}}
 * （见 {@link RedisConstants#bizLikedKey}）。写入路径（{@code SADD/SREM}，即 {@link #like} /
 * {@link #unlike}）与读取路径（{@code SISMEMBER} / {@code SCARD}，即 {@link #isBizLiked(List, String)} /
 * {@link #getLikedTimes}）共用同一个拼法，任何一边把格式改漂了，立刻表现为
 * "写进去 3 个、查出来 0 个"（或"取消点赞删不掉"）。</p>
 *
 * <p><b>为什么 key 里必须有 bizType</b>：{@code bizId} 由各业务自己发号，QA 的 id 与 NOTE 的 id
 * 完全可能相等。集合若不含类型，两者就会共用同一个 Set，查"我点过赞吗"必然误判 ——
 * 这正是 {@code GET /v2/likes/list} 的原始 bug。类型进了 key 之后，同号不同类的记录落在
 * 两个互不相干的集合里，从数据结构上根除误判。</p>
 *
 * <p><b>没有旧结构，所以既无降级、也无迁移</b>：本项目是全新环境，Redis 里从来没有过不含 bizType 的
 * {@code likes:set:biz:{bizId}}，因此本类<b>不做双读</b>（读新 key 失败再读旧 key）、
 * 也没有任何降级路径。双读会让服务长期背着两套 key 结构，而且合并出来的结果依旧是错的
 * （不含类型的集合无法按类型过滤）；既然没有存量数据要照顾，就没有任何理由保留它，
 * 更不需要迁移脚本。key 结构的完整说明见 {@link RedisConstants} 的类注释。</p>
 *
 * <p><b>★ bizType 缺失时返回空结果，而不是"不分类查"</b>：{@link #isBizLiked(List, String)} 与
 * {@link #getLikedTimes(Collection, String)} 在 bizType 为 null/空白时直接返回空集合 / 空 Map
 * 并打一条 warn，理由见各自方法的注释：宁可"图标不亮"，也不返回别人的点赞数据。</p>
 *
 * <p><b>gRPC 与 HTTP 两个入口读同一套 key</b>：{@code RemarkService.proto} 的
 * {@code IsBizLikedRequest} / {@code GetLikedTimesRequest} 都带 {@code bizType}（字段号 2），
 * tj-learning 在笔记 / 回答列表里分别传 {@code NOTE} / {@code QA}，
 * 所以不存在"某个入口拿不到业务类型"的情况。</p>
 *
 * @author 虎哥
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LikedRecordServiceRedisImpl extends ServiceImpl<LikedRecordMapper, LikedRecord>
        implements ILikedRecordService {

    /** 消息发送助手（SCSt 版，Bean 由 tj-common 的 MqConfig 自动装配；老项目是 RabbitMqHelper） */
    private final StreamMqHelper mqHelper;

    private final StringRedisTemplate redisTemplate;

    /** 查"内容作者"（笔记 / 回答的 user_id），用于"有人赞了你"的站内通知（SDK 自动装配） */
    private final LearningGrpcClient learningClient;

    /** 投递站内通知（含跳转目标 bizId/bizType），让前端点消息能跳过去（message-api 自动装配） */
    private final MessageGrpcClient messageClient;

    @Override
    public void addLikeRecord(LikeRecordFormDTO recordDTO) {
        // 1.基于前端的参数，判断是执行点赞还是取消点赞
        boolean success = recordDTO.getLiked() ? like(recordDTO) : unlike(recordDTO);
        // 2.判断是否执行成功，如果失败，则直接结束
        //    （SADD/SREM 的返回值就是"是否真的改变了集合"，因此重复点赞、重复取消都不会走到下面）
        if (!success) {
            return;
        }
        // 3.★ 站内通知（best-effort）：把"有人赞了你的内容"投递给内容作者。
        //   ⚠️ 必须放在下面那个 early return **之前**：那个 return 的语义是"跳过写待通知队列"，
        //   而 NOTE 恰好是被跳过的那一类 —— 偏偏"笔记被赞"正是最需要通知的场景。
        //   放到 return 之后，等于这个功能对笔记永远不生效。
        if (Boolean.TRUE.equals(recordDTO.getLiked())) {
            notifyContentOwner(recordDTO);
        }
        // 4.★ 只有"存在消费端"的业务类型才需要算点赞数并写待通知队列（见 LikeBizType.NOTIFIABLE）。
        //   不在其中的类型（如 NOTE）**必须在这里就返回**，理由是那个 ZSet 的语义：
        //   likes:times:type:{bizType} 是要被 LikedTimesCheckJob 用 ZPOPMIN 取走（取走即删）的队列，
        //   没人取走的类型写进去就是只增不减、无界增长；而且 NOTE 即使被取走也发不到对应消费端
        //   （一个 SCSt 绑定名只能有一个 routingKey，NOTE 只能借 QA 的 key，
        //   被 tj-learning 当作 interaction_reply.id 匹配 → 0 行更新）。NOTE 的点赞数走
        //   GetLikedTimes 的 SCARD 实时查，不需要、也不经过这里。
        //   注意：这里只跳过"写待通知队列"，上面的 SADD/SREM（点赞集合）对所有类型照常执行 ——
        //   它才是 SCARD 计数与 isBizLiked 的数据源，绝不能跟着一起跳过。
        //   判空前置于 contains：List.of 的不可变集合 contains(null) 会抛 NPE。
        String bizType = recordDTO.getBizType();
        if (bizType == null || !LikeBizType.NOTIFIABLE.contains(bizType)) {
            return;
        }
        // 5.统计点赞总数（Set 的基数就是点赞人数）
        //    统计的也必须是"带类型的集合"：计数与第 2 步写入的是同一个 key，否则会把
        //    另一个业务类型的同名 id 的赞也算进来，点赞数直接虚高。
        Long likedTimes = redisTemplate.opsForSet()
                .size(RedisConstants.bizLikedKey(bizType, recordDTO.getBizId()));
        if (likedTimes == null) {
            return;
        }
        // 6.把点赞总数写进 Redis 的 ZSet（score = 点赞数）。
        //    注意这里是"写**待通知的增量队列**"，不是发消息：发消息由 readLikedTimesAndSendMessage
        //    批量做（ZPOPMIN 取走即删），这样一次点赞不会产生一条 MQ 消息
        //    （热门对象每秒可能几十次点赞）。
        //    ★ 这个 ZSet **不是查询用的点赞数存储**：查点赞数走的是点赞集合的 SCARD
        //    （见 getLikedTimes）。它只是"还没有通知给业务方"的对象的暂存队列，
        //    被消费掉的对象从里面消失属于正常现象，不能被当成"点赞数变成 0"。
        redisTemplate.opsForZSet().add(
                RedisConstants.LIKES_TIMES_KEY_PREFIX + bizType,
                recordDTO.getBizId().toString(),
                likedTimes
        );
    }

    /**
     * 把"有人赞了你的内容"投递成一条站内通知（best-effort）。
     *
     * <p><b>链路</b>：{@code tj-remark} 点赞成功 → gRPC 问 {@code tj-learning} 要内容归属
     * （{@code LearningService.GetBizOwner}，返回作者id + 所属课程id）→ 再 gRPC 让 {@code tj-message}
     * 落一条带 {@code bizId}/{@code bizType} 的站内通知（{@code MessageService.CreateInboxNotice}）。
     * 前端点这条消息时就能直接跳到对应的课程 / 问题（跳转逻辑见 {@code myMessage.vue}）。</p>
     *
     * <p><b>★ 跳转目标为什么要翻译（笔记 → 课程）</b>：前端只认两种落点 ——
     * {@code QA → /ask/askDetails?id=<问题id>}、{@code COURSE → /classDetails?id=<课程id>}。
     * 笔记<b>没有独立路由</b>（只能在课程学习页里看），而那条路由读的参数是<b>课程 id</b>；
     * 若把笔记通知的目标写成 {@code (笔记id, "NOTE")}，要么前端不认识 NOTE 而不跳，
     * 要么将来有人给 NOTE 加上映射后拿笔记 id 当课程 id 跳 —— 落到一个完全不相干的课程页，
     * 比不跳更糟。所以这里把落点在<b>写入通知时</b>就翻译成笔记所属的课程
     * （{@code (note.course_id, "COURSE")}），前端不需要知道笔记的存在。</p>
     *
     * <p><b>★ courseId 缺失（&le;0）时宁可不给目标</b>：{@code bizId}/{@code bizType} 两个都不传，
     * 通知退化成纯信息（点进去只标记已读）。历史笔记可能没有 course_id，这时任何"猜一个 id"
     * 的做法都会跳错页；而"少一次跳转"只是体验损失，能被用户理解。</p>
     *
     * <p><b>通知分类与跳转目标是两件事</b>：分类（{@code InboxNoticeType.fromLikeBizType}）
     * 按<b>内容类型</b>给（NOTE→1 / QA→2），决定这条消息归到前端哪个标签页；
     * 跳转目标（{@code (bizId, bizType)}）只决定点进去去哪。把分类跟着跳转目标改成 COURSE，
     * 会让"笔记被赞"凭空跑到别的标签页里去。</p>
     *
     * <p><b>★ 为什么整段 try/catch 且只打 warn</b>：点赞是主流程（用户点一下必须成功），
     * 通知是附加价值。跨服务调用会因为网络抖动、目标服务未起、Nacos 解析失败等各种原因失败，
     * 任何一个失败都不该让"点赞"这个动作报错 —— 否则就是把一个附加功能变成了点赞的单点故障。
     * 失败只记 warn，靠日志发现问题，不回滚点赞。</p>
     *
     * <p><b>为什么自己赞自己要跳过</b>：给自己发"有人赞了你"是骚扰。
     * 作者查不到时也必须跳过 —— {@code getBizOwner} 用 {@code userId=0} 表示"查不到"（约定见
     * {@code GetBizOwnerResponse} 的注释），{@code 0} 不是合法用户 id，不能拿去发通知。</p>
     */
    private void notifyContentOwner(LikeRecordFormDTO recordDTO) {
        try {
            Long likerId = UserContext.getUser();
            Long bizId = recordDTO.getBizId();
            String bizType = recordDTO.getBizType();
            // 参数不全会让下游只能返回 0 / 空，先拦掉，省一次注定无效的往返
            if (likerId == null || bizId == null || bizId <= 0 || bizType == null || bizType.isBlank()) {
                return;
            }
            // 客户端契约：查不到/失败都返回 userId=0、courseId=0 的空对象，不会返回 null
            BizOwnerDTO owner = learningClient.getBizOwner(bizId, bizType);
            Long ownerId = owner == null ? null : owner.getUserId();
            // 0 = 查不到作者（约定值）；ownerId == likerId = 自己赞自己
            if (ownerId == null || ownerId <= 0 || ownerId.equals(likerId)) {
                return;
            }
            boolean isNote = LikeBizType.NOTE.equals(bizType);
            // 跳转目标：默认"原样"（QA 及将来可能新增的类型，由前端按类型决定落点）
            Long targetBizId = bizId;
            String targetBizType = bizType;
            String targetBizExt = null;
            if (isNote) {
                Long courseId = owner.getCourseId();
                if (courseId != null && courseId > 0) {
                    // 笔记 → 它所属课程的**学习页**（前端 LEARNING → /learning?id=<课程id>&sectionId=<小节id>）。
                    // 为什么落到学习页而不是课程详情页：用户收到"有人赞了你的笔记"，最想看的是
                    // 那条笔记本身所在的播放页，而不是课程的售卖页。
                    // 为什么不用笔记 id：/learning?id= 读的是课程 id，笔记 id 传过去必然落错页。
                    targetBizId = courseId;
                    targetBizType = InboxJumpType.LEARNING;
                    // 小节 id 通过 bizExt 带上：学习页需要「课程id + 小节id」两个值才能直接定位，
                    // 只有一个 bizId 装不下第二个值（见 InboxJumpType.LEARNING 的注释）。
                    // 取不到小节时留空：前端退化成"只给课程"，落到该课程的学习页（仍可跳，只是不精确）。
                    Long sectionId = owner.getSectionId();
                    targetBizExt = sectionId != null && sectionId > 0 ? String.valueOf(sectionId) : null;
                } else {
                    // courseId 缺失：不给目标（全部为 null），只发一条纯信息通知。
                    // 为什么不用笔记 id 兜底：它在前端没有对应路由，给了就是"点了跳错页"，
                    // 比"点了只标记已读"更糟 —— 前者会误导用户，后者只是少一个便利。
                    targetBizId = null;
                    targetBizType = null;
                }
            }
            messageClient.createInboxNotice(
                    ownerId,
                    // 点赞的"业务类型"（字符串）与通知的"分类"（数字）是两回事，用常量显式映射，
                    // 不靠数值巧合强转（见 InboxNoticeType 的类注释）。
                    // ★ 分类只跟内容类型走（NOTE→1 / QA→2），不跟上面的跳转目标走：
                    //   分类决定消息归到前端哪个标签页，跳转目标决定点进去去哪。
                    InboxNoticeType.fromLikeBizType(bizType),
                    isNote ? "收到新的笔记点赞" : "收到新的回答点赞",
                    isNote ? "有人赞了你的笔记，点击查看" : "有人赞了你的回答，点击查看",
                    targetBizId,
                    targetBizType,
                    targetBizExt);
        } catch (Exception e) {
            // 绝不外抛：见方法注释"为什么整段 try/catch"
            log.warn("投递点赞站内通知失败（不影响点赞本身）：bizType={}, bizId={}",
                    recordDTO.getBizType(), recordDTO.getBizId(), e);
        }
    }

    @Override
    public Set<Long> isBizLiked(List<Long> bizIds, String bizType) {
        // 1.获取登录用户id（HTTP 链路来自网关透传的 user-info 头，
        //   gRPC 链路来自 UserRelayServerInterceptor，两者都写的是 tj-common 的 UserContext）
        Long userId = UserContext.getUser();
        // 2.取不到用户 / 入参为空时直接返回空集合：
        //   - 取不到用户说明这条链路没有身份（未登录 / 未经网关直连），"谁点过赞"无从谈起；
        //   - 这里必须降级而不是抛错，理由见接口注释（调用方只用来回显一个图标）。
        if (userId == null || CollUtils.isEmpty(bizIds)) {
            return CollUtils.emptySet();
        }
        // 2.1 bizType 也是必传的：点赞集合的 key 里带着业务类型，没有类型就定位不到集合。
        //   为什么返回空集合而不是"不分类查"：不分类正是 GET /v2/likes/list 的原始 bug ——
        //   QA 与 NOTE 的同号 id 混在一起，会把**别人的**赞当成当前用户点过的。
        //   返回空的后果只是"图标不亮"（调用方按未点赞展示），比返回错数据轻得多；
        //   同时打一条 warn 方便定位是哪个调用方漏传了 bizType。
        //   不抛异常：调用方只用来回显图标，抛错会把整个列表查询带崩。
        if (bizType == null || bizType.isBlank()) {
            log.warn("查询点赞状态缺少 bizType（bizType 必传），已返回空集合而不做不分类查询：userId={}, bizIds={}",
                    userId, bizIds);
            return CollUtils.emptySet();
        }
        // 3.逐个判断"当前用户是否在该业务对象的点赞集合里"
        //   【与老项目的一处有意差异】老项目用 executePipelined + StringRedisConnection.sIsMember
        //   做管道批处理；新项目的 Spring Data Redis 里这层连接 API 已过时
        //   （同样的处理见 tj-promotion 的 CouponServiceImpl：那里也把 executePipelined 换成了等价写法）。
        //   批量大小只有一屏数据（几十个 bizId），管道省下的是几十次 RTT 的量级，
        //   换来的是"用了过时 API、以后升级 Redis 客户端要再改一次"，不划算。
        //   key 由 RedisConstants.bizLikedKey 统一拼：bizType 已在上一步判过非空白，
        //   拼出来的必然是类型化 key（likes:set:biz:type:{bizType}:{bizId}），不存在旧结构。
        Set<Long> likedBizIds = new HashSet<>(bizIds.size());
        for (Long bizId : bizIds) {
            if (bizId == null) {
                continue;
            }
            Boolean member = redisTemplate.opsForSet()
                    .isMember(RedisConstants.bizLikedKey(bizType, bizId), userId.toString());
            if (Boolean.TRUE.equals(member)) {
                likedBizIds.add(bizId);
            }
        }
        // 4.返回结果
        return likedBizIds;
    }

    @Override
    public Map<Long, Integer> getLikedTimes(Collection<Long> bizIds, String bizType) {
        // 1.bizType 必传：点赞集合的 key 里带着业务类型（likes:set:biz:type:{bizType}:{bizId}），
        //   没有类型就无法定位 key。这里直接返回空 Map 而不是"猜一个类型"或"遍历所有类型"：
        //   - 猜错类型会返回**别的业务类型**的点赞数，那是错误数据，比返回空（上层按 0 展示）严重；
        //   - 遍历所有类型同样不成立，因为同一个 bizId 在 QA / NOTE 下都有可能有值，
        //     合并时无法判断该取哪一个。
        //   注意：**空值不等于 0**。返回空 Map 的含义是"查不到/无法查"，由调用方（SDK 客户端与
        //   tj-learning）统一按 0 兜底，本层不替它们决定展示成什么。
        if (CollUtils.isEmpty(bizIds)) {
            return CollUtils.emptyMap();
        }
        // 1.1 缺 bizType 时同样打一条 warn 再返回空：这是"无法查询"，不是"没有数据"，
        //     日志是排查"某个调用方漏传类型"的唯一线索（本层不抛异常，调用方只用来回显数字）。
        if (bizType == null || bizType.isBlank()) {
            log.warn("查询点赞数缺少 bizType（bizType 必传），已返回空 Map 而不猜默认类型：bizIds={}", bizIds);
            return CollUtils.emptyMap();
        }
        // 2.★ 数据源是"点赞用户集合的基数"（SCARD），**不是** likes:times:type:{bizType} 那个 ZSet 的 score。
        //   为什么不能拿那个 ZSet 当查询源：它是**待通知的增量队列**，readLikedTimesAndSendMessage
        //   用 ZPOPMIN 把成员取走即删（弹给 MQ 消费者去回写业务库）。也就是说"已经被通知过"的对象
        //   在它里面根本不存在了 —— 只要 LikedTimesCheckJob 真的被调度起来，查出来的点赞数就会整片
        //   变回 0，直到用户再点一次赞才重新写回。这是"任务不跑时看着正常、一跑就错"的定时炸弹
        //   （详见 RedisConstants.LIKES_TIMES_KEY_PREFIX 的注释）。
        //   而点赞集合 likes:set:biz:type:{bizType}:{bizId} 是**永久且权威**的：点过赞的 userId
        //   全都记在里面（由 like/unlike 的 SADD/SREM 维护，Set 天然去重），它的基数就是当前真实
        //   点赞数 —— 精确（不是增量、不是缓存）、与 ZPOPMIN 的队列语义完全不冲突、QA / NOTE 通用，
        //   也不需要给 note 表加 liked_times 列。
        //   key 一律用 RedisConstants.bizLikedKey 拼：与写入路径（like/unlike）共用同一份拼法，
        //   避免格式在两处漂移（比如少一个冒号就会变成"写进去 3 个、查出 0 个"）。
        //
        //   为什么是 SCARD 而不是 SMEMBERS（opsForSet().members）：一个热门对象的点赞集合可能有
        //   几十万个成员，SMEMBERS 会把整个集合搬进应用内存，只为数一个数；SCARD 是 O(1) 且不传输成员。
        //
        //   为什么用管道而不是逐个发命令：一次调用查的是一屏（几十个）bizId，逐个 SCARD 就是几十次
        //   RTT；executePipelined 把它们合并成一次往返。这里用的是 Spring Data Redis 现役的
        //   connection.setCommands().sCard(...)（commands() 体系），不是已过时的 StringRedisConnection
        //   那一套；管道结果按命令下发顺序一一对应。
        List<Long> queryIds = new ArrayList<>(bizIds.size());
        List<byte[]> keys = new ArrayList<>(bizIds.size());
        for (Long bizId : bizIds) {
            // 入参里可能有 null（调用方从别处拼来的 id 集合）：必须跳过，否则会拼出
            // likes:set:biz:type:QA:null 这种既查不到、又白占一个管道位的怪 key
            if (bizId == null) {
                continue;
            }
            queryIds.add(bizId);
            // 用模板自己的 key 序列化器（StringRedisTemplate 即 UTF-8），保证与写入路径
            // opsForSet() 序列化出来的 key 逐字节一致 —— 自己 getBytes 一旦将来改了序列化配置，
            // 就会变成"写进去、查不到"。
            keys.add(redisTemplate.getStringSerializer()
                    .serialize(RedisConstants.bizLikedKey(bizType, bizId)));
        }
        if (queryIds.isEmpty()) {
            return CollUtils.emptyMap();
        }
        // 3.一次管道下发全部 SCARD（只取基数，绝不 SMEMBERS）
        List<Object> cards = redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
            for (byte[] key : keys) {
                connection.setCommands().sCard(key);
            }
            // 管道里只下命令、不取结果；结果由 executePipelined 关闭管道后按顺序统一返回
            return null;
        });
        Map<Long, Integer> likedTimesMap = new HashMap<>(queryIds.size());
        int resultSize = cards == null ? 0 : Math.min(queryIds.size(), cards.size());
        for (int i = 0; i < resultSize; i++) {
            // 4.基数为 0 的**不放进结果**（保持改造前的口径：查不到不放进结果，调用方按 0 兜底）。
            //   集合不存在时 SCARD 就是 0，正好等于"该对象从没被赞过"——
            //   让"确实是 0"与"查不到"在数据层就分开，上层写 getOrDefault(id, 0) 即可，不必区分两者。
            //   结果条数少于入参数（理论上不该发生）时同样按"查不到"处理，绝不用 0 冒充查到。
            Object card = cards.get(i);
            if (card instanceof Long count && count > 0) {
                likedTimesMap.put(queryIds.get(i), count.intValue());
            }
        }
        // 5.返回结果
        return likedTimesMap;
    }

    @Override
    public void readLikedTimesAndSendMessage(String bizType, int maxBizSize) {
        // 1.从"待通知的增量队列"里取出并移除一批点赞数
        //    （★ 这是通知链路，不是查询链路：查点赞数走点赞集合的 SCARD，见 getLikedTimes）
        //    用 popMin 而不是 range+remove：POPMIN 是原子操作，多个实例同时跑这个任务时，
        //    同一条数据只会被其中一个实例取走，不会重复通知业务方。
        String key = RedisConstants.LIKES_TIMES_KEY_PREFIX + bizType;
        Set<ZSetOperations.TypedTuple<String>> tuples = redisTemplate.opsForZSet().popMin(key, maxBizSize);
        if (CollUtils.isEmpty(tuples)) {
            return;
        }
        // 2.数据转换
        List<LikedTimesDTO> list = new ArrayList<>(tuples.size());
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            String bizId = tuple.getValue();
            Double likedTimes = tuple.getScore();
            if (bizId == null || likedTimes == null) {
                continue;
            }
            list.add(LikedTimesDTO.of(Long.valueOf(bizId), likedTimes.intValue()));
        }
        if (list.isEmpty()) {
            return;
        }
        // 3.发送MQ消息
        //    【与老项目的关键差异】老项目是 mqHelper.send(交换机, routingKey, 消息体)，
        //    routingKey 由代码用 StringUtils.format("{}.times.changed", bizType) 拼出来，
        //    所以同一个方法能分别发 QA.times.changed 与 NOTE.times.changed。
        //    新项目是纯 Spring Cloud Stream：**一个绑定名唯一确定一组 (destination, routingKey)**，
        //    key 写在 docker/nacos/remark-service.yaml 里，代码里不再传 key。
        //    因此调用方只允许传 LikeBizType.NOTIFIABLE 里的 bizType（目前只有 QA），
        //    否则会把 NOTE 的点赞数当成回答的点赞数写进 tj-learning 的 interaction_reply；
        //    写入侧（addLikeRecord）同样只往 NOTIFIABLE 的桶里写，两端范围保持一致。
        mqHelper.send(MqConstants.Binding.LIKE_RECORD_OUT, list);
    }

    /**
     * 取消点赞：把当前用户从该业务对象的点赞集合里移除。
     *
     * <p><b>key 必须与 {@link #like} 完全一致（带 bizType）</b>：点赞与取消点赞操作的是同一个集合上的
     * {@code SADD} / {@code SREM}，两边拼 key 的方式一旦漂移（比如少一段 bizType），
     * 就会出现"点赞加进了 A 集合、取消点赞去删 B 集合"：取消失败（返回 false → 不统计、不发通知），
     * 而且 A 集合里的那个赞永远删不掉。</p>
     *
     * @return true 表示确实移除了一条（即本次调用真的取消了点赞）
     */
    private boolean unlike(LikeRecordFormDTO recordDTO) {
        // 1.获取用户id
        Long userId = UserContext.getUser();
        if (userId == null) {
            return false;
        }
        // 2.获取Key（bizType 由 LikeRecordFormDTO 的 @NotNull 保证非空，正常永远落类型化 key）
        String key = RedisConstants.bizLikedKey(recordDTO.getBizType(), recordDTO.getBizId());
        // 3.执行SREM命令
        Long result = redisTemplate.opsForSet().remove(key, userId.toString());
        return result != null && result > 0;
    }

    /**
     * 点赞：把当前用户加入该业务对象的点赞集合。
     *
     * @return true 表示新增了一条（即本次调用真的点了赞；重复点赞返回 false）
     */
    private boolean like(LikeRecordFormDTO recordDTO) {
        // 1.获取用户id
        Long userId = UserContext.getUser();
        if (userId == null) {
            return false;
        }
        // 2.获取Key（带 bizType：QA 与 NOTE 的赞从此互不干扰）
        String key = RedisConstants.bizLikedKey(recordDTO.getBizType(), recordDTO.getBizId());
        // 3.执行SADD命令（Set 天然去重，返回值就是"新增了几个"，所以重复点赞返回 0）
        Long result = redisTemplate.opsForSet().add(key, userId.toString());
        return result != null && result > 0;
    }
}
