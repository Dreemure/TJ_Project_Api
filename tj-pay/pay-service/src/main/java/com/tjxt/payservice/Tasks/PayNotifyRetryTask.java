package com.tjxt.payservice.Tasks;

import com.tjxt.payservice.Entity.PayOrder;
import com.tjxt.payservice.Service.IPayOrderService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.BasicProcessor;

import java.util.List;

/**
 * 支付成功事件补偿任务。
 *
 * <p>支付回调先把支付单置为成功，再投递 RabbitMQ。投递失败时支付单保留在待通知状态，
 * 本任务定期重发，直到成功或达到十次上限。交易服务使用状态条件更新处理重复事件。</p>
 */
@Slf4j
@Component("payNotifyRetryHandler")
@RequiredArgsConstructor
public class PayNotifyRetryTask implements BasicProcessor {

    private final IPayOrderService payOrderService;

    @Override
    public ProcessResult process(TaskContext context) {
        PageDTO<PayOrder> page = payOrderService.queryNotifyPendingByPage(1, 100);
        List<PayOrder> orders = page.getList();
        for (PayOrder order : orders) {
            try {
                payOrderService.retryNotify(order);
            } catch (Exception e) {
                log.error("补偿支付成功事件失败，payOrderId={}", order.getId(), e);
                payOrderService.markNotifyFailed(order.getId());
            }
        }
        return new ProcessResult(true, "补偿支付成功事件 " + orders.size() + " 条");
    }
}
