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
 * 定时投递点赞数变化，Bean 名为 likedTimesCheckJob，执行周期由调度平台配置。
 * <p>只处理有消费端的 NOTIFIABLE 类型；从通知 ZSet 取值，实际点赞关系仍保存在 Set。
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
