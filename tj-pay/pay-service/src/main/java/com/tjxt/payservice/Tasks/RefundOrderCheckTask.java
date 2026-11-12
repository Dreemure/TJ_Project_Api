package com.tjxt.payservice.Tasks;

import com.tjxt.payservice.Entity.RefundOrder;
import com.tjxt.payservice.Service.IRefundOrderService;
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
 * 退款单对账任务：扫描"结果未知（退款中）"的退款单，向渠道查询真实退款状态并回写、发 MQ。
 *
 * <p>迁移自老项目 xxl-job 的 {@code RefundOrderCheckTask#checkRefundOrderStatus}
 * （{@code @XxlJob("refundOrderCheckHandler")}），Bean 名沿用老 handler 名。</p>
 *
 * <p>分片 → 分页的平移方式、{@code jobParams} 的含义、单笔失败不中断整页的处理，
 * 均与 {@link PayOrderCheckTask} 相同（理由见那里的类注释）。
 * 退款单对账的必要性：微信/支付宝的退款是<b>异步</b>到账的，申请时只能拿到"已受理"，
 * 必须靠这个任务把 {@code UN_KNOWN} 的单子推进到终态，否则业务端永远拿不到退款结果。</p>
 */
@Slf4j
@Component("refundOrderCheckHandler")
@RequiredArgsConstructor
public class RefundOrderCheckTask implements MapProcessor {

    /** 默认每页条数：与老代码 {@code StringUtils.isNumeric(jobParam) ? parse : 10} 一致 */
    private static final int DEFAULT_PAGE_SIZE = 10;

    /** 子任务名：仅用于 PowerJob 控制台展示与结果分组 */
    private static final String SUB_TASK_NAME = "REFUND_ORDER_PAGE";

    private final IRefundOrderService refundOrderService;

    @Override
    public ProcessResult process(TaskContext context) throws Exception {
        String jobParam = context.getJobParams();
        int pageSize = StringUtils.isNumeric(jobParam) ? Integer.parseInt(jobParam) : DEFAULT_PAGE_SIZE;

        // 1. 根任务：算出总页数并拆分子任务（每个子任务负责一页）
        if (isRootTask()) {
            PageDTO<RefundOrder> firstPage = refundOrderService.queryRefundingOrderByPage(1, pageSize);
            if (firstPage.isEmpty()) {
                return new ProcessResult(true, "无待对账的退款单");
            }
            long total = firstPage.getTotal() == null ? 0L : firstPage.getTotal();
            long totalPages = (total + pageSize - 1) / pageSize;
            List<Integer> pages = new ArrayList<>((int) totalPages);
            for (int page = 1; page <= totalPages; page++) {
                pages.add(page);
            }
            map(pages, SUB_TASK_NAME);
            return new ProcessResult(true, "已分发 " + totalPages + " 个分页子任务，共 " + total + " 笔待对账退款单");
        }

        // 2. 子任务：处理自己那一页
        Integer page = (Integer) context.getSubTask();
        PageDTO<RefundOrder> result = refundOrderService.queryRefundingOrderByPage(page, pageSize);
        if (result.isEmpty()) {
            return new ProcessResult(true, "第 " + page + " 页无待对账退款单");
        }
        int handled = 0;
        // 3. 逐个检查退款单：单笔失败不能中断整页（老代码也是 try/catch 后继续）
        for (RefundOrder refundOrder : result.getList()) {
            try {
                refundOrderService.checkRefundOrder(refundOrder);
                handled++;
            } catch (Exception e) {
                log.error("处理退款订单状态异常：退款单号={}，业务子订单号={}",
                        refundOrder.getRefundOrderNo(), refundOrder.getBizRefundOrderNo(), e);
            }
        }
        return new ProcessResult(true, "第 " + page + " 页处理完成：成功 " + handled + "/" + result.getList().size());
    }
}
