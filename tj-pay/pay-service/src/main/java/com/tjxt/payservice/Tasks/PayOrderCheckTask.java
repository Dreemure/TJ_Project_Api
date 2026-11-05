package com.tjxt.payservice.Tasks;

import com.tjxt.payservice.Entity.PayOrder;
import com.tjxt.payservice.Service.IPayOrderService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.MapProcessor;

import java.util.ArrayList;
import java.util.List;

/**
 * 支付单对账任务，Bean 名为 payOrderCheckHandler。
 * <p>根任务按页拆分 Map 子任务；jobParams 为每页条数，非法时默认 10。
 */
@Slf4j
@Component("payOrderCheckHandler")
@RequiredArgsConstructor
public class PayOrderCheckTask implements MapProcessor {

    /** 默认每页条数：与老代码 {@code StringUtils.isNumeric(jobParam) ? parse : 10} 一致 */
    private static final int DEFAULT_PAGE_SIZE = 10;

    /** 子任务名：仅用于 PowerJob 控制台展示与结果分组 */
    private static final String SUB_TASK_NAME = "PAY_ORDER_PAGE";

    private final IPayOrderService payOrderService;

    @Override
    public ProcessResult process(TaskContext context) throws Exception {
        String jobParam = context.getJobParams();
        int pageSize = StringUtils.isNumeric(jobParam) ? Integer.parseInt(jobParam) : DEFAULT_PAGE_SIZE;

        // 1. 根任务：算出总页数并拆分子任务（每个子任务负责一页）
        if (isRootTask()) {
            PageDTO<PayOrder> firstPage = payOrderService.queryPayingOrderByPage(1, pageSize);
            if (firstPage.isEmpty()) {
                return new ProcessResult(true, "无待对账的支付单");
            }
            long total = firstPage.getTotal() == null ? 0L : firstPage.getTotal();
            long totalPages = (total + pageSize - 1) / pageSize;
            List<Integer> pages = new ArrayList<>((int) totalPages);
            for (int page = 1; page <= totalPages; page++) {
                pages.add(page);
            }
            map(pages, SUB_TASK_NAME);
            return new ProcessResult(true, "已分发 " + totalPages + " 个分页子任务，共 " + total + " 笔待对账支付单");
        }

        // 2. 子任务：处理自己那一页
        Integer page = (Integer) context.getSubTask();
        PageDTO<PayOrder> result = payOrderService.queryPayingOrderByPage(page, pageSize);
        if (result.isEmpty()) {
            return new ProcessResult(true, "第 " + page + " 页无待对账支付单");
        }
        int handled = 0;
        // 3. 逐个检查支付单：单笔失败不能中断整页（老代码也是 try/catch 后继续）
        for (PayOrder payOrder : result.getList()) {
            try {
                payOrderService.checkPayOrder(payOrder);
                handled++;
            } catch (Exception e) {
                log.error("处理订单支付状态异常：支付单号={}，业务单号={}",
                        payOrder.getPayOrderNo(), payOrder.getBizOrderNo(), e);
            }
        }
        return new ProcessResult(true, "第 " + page + " 页处理完成：成功 " + handled + "/" + result.getList().size());
    }
}
