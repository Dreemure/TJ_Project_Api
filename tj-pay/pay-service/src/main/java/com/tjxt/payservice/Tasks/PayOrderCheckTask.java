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
 * 支付单对账任务：扫描"待支付"的支付单，逐个向渠道查询真实状态并回写。
 *
 * <p>迁移自老项目 xxl-job 的 {@code PayOrderCheckTask#checkPayOrderStatus}
 * （{@code @XxlJob("payOrderCheckHandler")}）。<b>Bean 名沿用老 handler 名</b>
 * {@code payOrderCheckHandler}：PowerJob 的 BUILT_IN 处理器就是按 Bean 名查找的，
 * 这样运维在 PowerJob 控制台配置的任务标识与老项目一致，排障话术不用改。</p>
 *
 * <h3>分片/分页语义如何平移</h3>
 * <p>老代码：{@code index = XxlJobHelper.getShardIndex() + 1} 作为页码、
 * {@code jobParam} 作为每页条数，也就是"<b>一个分片处理一页</b>"，
 * 分片数 = 执行器数量，靠调度中心配置保证不重不漏。</p>
 * <p>PowerJob 的等价物是 {@link MapProcessor} 的"根任务拆子任务"模型：
 * 根任务先查一次总数算出总页数，再按页 {@code map(...)} 成子任务，
 * 由 PowerJob 自己分发到各 worker 执行（见 tj-message 的 {@code NoticeJobProcessor}，
 * 本项目既有的 PowerJob 分页写法）。相比老实现，这个模型<b>不依赖"分片数恰好等于页数"</b>，
 * 少配一个执行器就不会漏页，语义更稳。</p>
 *
 * <h3>参数</h3>
 * <p>{@code jobParams} 仍是每页条数（与老代码同义）；非数字时默认 10。</p>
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
