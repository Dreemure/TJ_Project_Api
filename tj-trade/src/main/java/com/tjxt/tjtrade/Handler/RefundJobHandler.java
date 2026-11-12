package com.tjxt.tjtrade.Handler;

import com.tjxt.tjtrade.Entity.RefundApply;
import com.tjxt.tjtrade.Service.IRefundApplyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.BasicProcessor;
import tech.powerjob.worker.log.OmsLogger;

import java.util.List;

/**
 * 退款请求任务，每次处理 2 条；jobParams 指定页码，默认第 1 页。
 * <p>使用 BasicProcessor，不会自动拆页；多页调度需配置不同页码或另改 MapProcessor。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundJobHandler implements BasicProcessor {

    /** 每页处理的退款申请条数（与老项目一致，避免退款请求过于频繁） */
    private static final int PAGE_SIZE = 2;

    private final IRefundApplyService refundApplyService;

    @Override
    public ProcessResult process(TaskContext context) {
        OmsLogger logger = context.getOmsLogger();
        // 1.页码：优先取任务参数（等价于老项目的分片号 + 1），取不到就用第 1 页
        int index = parsePageIndex(context.getJobParams());
        try {
            // 2.分页查询审批通过（同意退款）的退款申请
            List<RefundApply> list = refundApplyService.queryApplyToSend(index, PAGE_SIZE);
            if (list == null || list.isEmpty()) {
                logger.info("第 {} 页没有待发送的退款申请", index);
                return new ProcessResult(true, "第 " + index + " 页无待处理退款申请");
            }
            // 3.循环处理退款申请
            for (RefundApply refundApply : list) {
                // 3.1.检查退款单状态，是否已经退款结束
                boolean refundFinished = refundApplyService.checkRefundStatus(refundApply);
                if (refundFinished) {
                    continue;
                }
                // 3.2.发送退款申请
                refundApplyService.sendRefundRequest(refundApply);
            }
            logger.info("第 {} 页退款申请处理完成，共 {} 条", index, list.size());
            return new ProcessResult(true, "第 " + index + " 页处理成功，共 " + list.size() + " 条");
        } catch (Exception e) {
            log.error("退款请求任务执行异常，page={}", index, e);
            logger.error("退款请求任务执行异常", e);
            return new ProcessResult(false, "执行失败：" + e.getMessage());
        }
    }

    /** 解析任务参数里的页码；非法或缺省时返回 1 */
    private int parsePageIndex(String jobParams) {
        if (jobParams == null || jobParams.isBlank()) {
            return 1;
        }
        try {
            int page = Integer.parseInt(jobParams.trim());
            return page > 0 ? page : 1;
        } catch (NumberFormatException e) {
            log.warn("任务参数不是合法页码，按第 1 页处理，jobParams={}", jobParams);
            return 1;
        }
    }
}
