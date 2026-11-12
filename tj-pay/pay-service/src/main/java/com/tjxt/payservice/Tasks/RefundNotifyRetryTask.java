package com.tjxt.payservice.Tasks;

import com.tjxt.payservice.Entity.RefundOrder;
import com.tjxt.payservice.Service.IRefundOrderService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.BasicProcessor;

import java.util.List;

/** 退款状态事件补偿任务。投递失败的终态退款消息会按次数上限重发。 */
@Slf4j
@Component("refundNotifyRetryHandler")
@RequiredArgsConstructor
public class RefundNotifyRetryTask implements BasicProcessor {

    private final IRefundOrderService refundOrderService;

    @Override
    public ProcessResult process(TaskContext context) {
        PageDTO<RefundOrder> page = refundOrderService.queryNotifyPendingByPage(1, 100);
        List<RefundOrder> orders = page.getList();
        for (RefundOrder order : orders) {
            try {
                refundOrderService.retryNotify(order);
            } catch (Exception e) {
                log.error("补偿退款状态事件失败，refundOrderId={}", order.getId(), e);
                refundOrderService.markNotifyFailed(order.getId());
            }
        }
        return new ProcessResult(true, "补偿退款状态事件 " + orders.size() + " 条");
    }
}
