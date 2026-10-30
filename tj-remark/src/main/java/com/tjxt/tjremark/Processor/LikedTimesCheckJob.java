package com.tjxt.tjremark.Processor;

import com.tjxt.tjremark.Service.ILikedRecordService;
import com.tjxt.tjmicroservice.Constants.LikeBizType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.BasicProcessor;
import tech.powerjob.worker.log.OmsLogger;

/**
 * 点赞数同步定时任务（PowerJob 版）。
 *
 * <p>移植自老项目 {@code com.tianji.remark.task.LikedTimesCheckTask}
 * （xxl-job 时代的 {@code @Scheduled(fixedDelay = 20000)}）。职责：
 * 把 Redis 里"变化过的"点赞数取出来（取走即删除），发给学习服务去更新
 * {@code interaction_reply.liked_times} 之类的冗余字段。</p>
 *
 * <p><b>调度方式的差异（必须知情）</b>：老项目靠 {@code @Scheduled} 固定 20 秒一次，
 * 频率写死在代码里。PowerJob 的调度频率属于**控制台配置**（cron 表达式），
 * 代码里没有 20 秒这个概念。因此本类只提供"做一轮"的能力，
 * 需要在 PowerJob 控制台给 {@code remark-service} 应用建一个任务：
 * 处理器填 {@code likedTimesCheckJob}（即本 Bean 的名字），
 * 调度周期填 20 秒（cron：{@code 0/20 * * * * ?}）以对齐老项目行为。</p>
 *
 * <p><b>★ 现在只处理"有消费端"的业务类型，即 {@code LikeBizType.NOTIFIABLE}（当前只有 QA）</b>：
 * 每轮把 {@code likes:times:type:QA} 这个 ZSet 里"变化过的"点赞数取走一批，
 * 交给 {@code readLikedTimesAndSendMessage} 发 MQ。
 * 再次强调这个 ZSet 是**待通知的增量队列**、不是点赞数存储：
 * 本任务属于"通知链路"，与 {@code GetLikedTimes} 的查询结果无关（见下一段）。</p>
 *
 * <p><b>★ 为什么不再遍历 NOTE（本轮的修复）</b>：一个 SCSt 绑定名只能对应一个 routingKey，
 * {@code likeRecord-out-0} 的 key 固定是 {@code QA.times.changed}，而全项目唯一消费端
 * （tj-learning 的 {@code LikeTimesChangeListener#listenReplyLikedTimesChange}）
 * 把消息里的 bizId 当作 {@code interaction_reply.id} 去 update。NOTE 的增量一旦被取走，
 * 就只能借 QA 的 key 发出去，note id 匹配不到任何回答记录 —— <b>0 行更新</b>，
 * 白跑一趟 MQ。所以 NOTE 的增量根本不该进这个队列：
 * 写入侧（{@code LikedRecordServiceRedisImpl#addLikeRecord}）已按 {@code NOTIFIABLE} 收敛，
 * 本轮起本任务也只遍历 {@code NOTIFIABLE}，两端范围一致。</p>
 *
 * <p><b>★ NOTE 的点赞数已经能查了，但靠的不是这条 MQ 链路</b>：
 * {@code RemarkService} 的 {@code GetLikedTimes} RPC 让 tj-learning 的笔记列表
 * 直接读 Redis 的点赞集合 {@code likes:set:biz:type:NOTE:{bizId}} 的基数（{@code SCARD}）
 * 拿实时点赞数（见 {@code NoteVO#likedTimes}），
 * 因此<b>不需要</b>再给 {@code note} 表加 {@code liked_times} 列、也不需要为 NOTE 单独加绑定与消费端。
 * NOTE 不进队列的后果只有一个：{@code likes:times:type:NOTE} 这个 key 不再被创建，
 * 这正是期望行为（它此前只增不减）。</p>
 *
 * <p><b>★ 查询链路与通知队列互不影响（本次修复后）</b>：
 * 修复前 {@code GetLikedTimes} 读的就是这里的 {@code likes:times:type:{bizType}} ZSet，
 * 于是 {@code ZPOPMIN} "取走即删"会把已通知过的对象从查询结果里抹掉，点赞数陆续变成 0 ——
 * 本任务一旦在控制台被真正调度起来就会踩到。
 * 现在查询改走点赞集合的 {@code SCARD}（永久且权威，由 SADD/SREM 维护），
 * 与本任务消费的 ZSet 是<b>两套互不相干的数据结构</b>：
 * 本任务每轮取走多少、取走哪些，都不再影响点赞数查询，反之亦然。
 * 保留 {@code ZPOPMIN} 只是为了省掉"每轮全量扫库 + 重复通知"，其代价不再外溢到读路径
 * （细节见 {@code RedisConstants} 的 {@code LIKES_TIMES_KEY_PREFIX} 注释）。</p>
 *
 * <p><b>调度频率</b>：PowerJob 的调度频率属于**控制台配置**（cron 表达式），代码里没有频率概念。
 * 需要在 PowerJob 控制台给 {@code remark-service} 应用建一个任务：处理器填
 * {@code likedTimesCheckJob}（即本 Bean 的名字），周期填 20 秒（cron：{@code 0/20 * * * * ?}）
 * 以对齐老项目。详见 docs/mq.md。</p>
 */
@Slf4j
@Component("likedTimesCheckJob")
@RequiredArgsConstructor
public class LikedTimesCheckJob implements BasicProcessor {

    /**
     * 单次最多处理的业务对象数（与老项目一致，避免一轮任务数据量过大）
     *
     * <p>需要处理的业务类型清单已下沉到 SDK 的 {@code LikeBizType.NOTIFIABLE}（唯一真相源，
     * 见那里的注释：为什么只有 QA、NOTE 为什么不在里面），
     * 本类不再保留自己的一份 {@code List.of("QA", "NOTE")} —— 那份副本正是会漂移的隐患。</p>
     */
    private static final int MAX_BIZ_SIZE = 30;

    private final ILikedRecordService recordService;

    @Override
    public ProcessResult process(TaskContext context) {
        OmsLogger logger = context.getOmsLogger();
        try {
            for (String bizType : LikeBizType.NOTIFIABLE) {
                recordService.readLikedTimesAndSendMessage(bizType, MAX_BIZ_SIZE);
            }
            logger.info("点赞数同步任务执行完成，bizTypes={}", LikeBizType.NOTIFIABLE);
            return new ProcessResult(true, "点赞数同步任务执行成功");
        } catch (Exception e) {
            // 两个日志都要打：logger 写进 PowerJob 控制台（运维看得到），log 写进服务日志（开发看得到）
            log.error("点赞数同步任务执行异常", e);
            logger.error("点赞数同步任务执行异常", e);
            return new ProcessResult(false, "执行失败：" + e.getMessage());
        }
    }
}
