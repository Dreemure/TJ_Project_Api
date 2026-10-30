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
 * 退款请求定时任务（PowerJob 版）。
 *
 * <p>移植自老项目 {@code com.tianji.trade.handler.RefundJobHandler}
 * （xxl-job 的 {@code @XxlJob("refundRequestJobHandler")}）。</p>
 *
 * <p><b>分片方式的差异（必须知情）</b>：老项目用 {@code XxlJobHelper.getShardIndex()} 取分片号当页码，
 * 每页只取 2 条以避免退款请求过于频繁。PowerJob 的 {@code BasicProcessor} <b>没有</b>
 * 等价的"分片索引" API（它的分片对应 Map / MapReduce 处理器）。
 * 因此这里退化为：</p>
 * <ul>
 *     <li>页码由任务参数 {@code jobParams} 指定（不填默认第 1 页），需要多页并发时，
 *         在 PowerJob 控制台配"多实例 + 不同 jobParams"即可达到与老项目分片相同的效果；</li>
 *     <li>每页条数固定 2（与老项目 {@code size = 2} 一致）。</li>
 * </ul>
 * <p>若后续希望完全用 PowerJob 原生分片，可改实现 {@code MapProcessor}
 * （参考 tj-message 的 {@code NoticeJobProcessor}：根任务按页码 map 出子任务）。</p>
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
