package com.tjxt.tjremark.Processor;

import com.tjxt.tjremark.Service.ILikedRecordService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.BasicProcessor;
import tech.powerjob.worker.log.OmsLogger;

import java.util.List;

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
 * <p><b>★ 只处理 "QA" 的原因（MQ routingKey 对齐的结论，详见类注释下方与 docs/mq.md）</b>：
 * 老项目这个任务遍历 {@code ["QA", "NOTE"]} 两个业务类型，并且用
 * {@code StringUtils.format("{}.times.changed", bizType)} 在代码里拼 routingKey，
 * 所以能分别发到 {@code QA.times.changed} 与 {@code NOTE.times.changed}。
 * 新项目是纯 Spring Cloud Stream：<b>一个绑定名唯一确定一组 (destination, routingKey)</b>，
 * 且 {@code likeRecord-out-0} 的 key 配在 {@code docker/nacos/remark-service.yaml} 里，
 * 代码无法按消息切换 key。全项目唯一在跑的消费端
 * （tj-learning 的 {@code LikeTimesChangeListener#listenReplyLikedTimesChange}）
 * 绑定的正是 {@code QA.times.changed}，把点赞数写回 {@code InteractionReply.likedTimes}，
 * 因此这里只能把 QA 的数据发到那个 key 上。</p>
 *
 * <p><b>如果把 NOTE 也塞进来会发生什么</b>：NOTE 的 bizId 是笔记 id，会被写进
 * {@code interaction_reply.liked_times}，即"用笔记的点赞数覆盖某条回答的点赞数" —— 这是数据污染，
 * 比"不发"严重得多。而按 NOTE 的 key 发又没有队列接收（静默丢弃），
 * 且 {@code Note} 实体目前没有 {@code likedTimes} 字段可落库。所以这里明确只处理 QA。
 * 恢复 NOTE 链路需要三件事（见报告）：tj-learning 的 Note 表加字段、加消费端与绑定、
 * 给 remark 侧新增一个绑定名并在 {@code MqConstants.Binding} 里加常量。</p>
 */
@Slf4j
@Component("likedTimesCheckJob")
@RequiredArgsConstructor
public class LikedTimesCheckJob implements BasicProcessor {

    /**
     * 需要处理的业务类型。老项目是 {@code List.of("QA", "NOTE")}，
     * 新项目只保留"有消费端、有落库字段"的 QA（理由见类注释）。
     *
     * <p>副作用（已知并接受）：{@code likes:times:type:NOTE} 这个 ZSet 不再被排空。
     * 它只在有人给 NOTE 类业务点赞时才新增条目（一个业务对象一条），
     * 增长速度极慢；等 NOTE 的消费端补齐后，本列表加回 "NOTE" 即可恢复排空。</p>
     */
    private static final List<String> BIZ_TYPES = List.of("QA");

    /** 单次最多处理的业务对象数（与老项目一致，避免一轮任务数据量过大） */
    private static final int MAX_BIZ_SIZE = 30;

    private final ILikedRecordService recordService;

    @Override
    public ProcessResult process(TaskContext context) {
        OmsLogger logger = context.getOmsLogger();
        try {
            for (String bizType : BIZ_TYPES) {
                recordService.readLikedTimesAndSendMessage(bizType, MAX_BIZ_SIZE);
            }
            logger.info("点赞数同步任务执行完成，bizTypes={}", BIZ_TYPES);
            return new ProcessResult(true, "点赞数同步任务执行成功");
        } catch (Exception e) {
            // 两个日志都要打：logger 写进 PowerJob 控制台（运维看得到），log 写进服务日志（开发看得到）
            log.error("点赞数同步任务执行异常", e);
            logger.error("点赞数同步任务执行异常", e);
            return new ProcessResult(false, "执行失败：" + e.getMessage());
        }
    }
}
