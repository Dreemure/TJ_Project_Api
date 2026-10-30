package com.tjxt.tjpromotion.Handler;

import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjpromotion.Service.ICouponService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.BasicProcessor;
import tech.powerjob.worker.log.OmsLogger;

/**
 * 定时发放优惠券任务（老项目 {@code CouponIssueTaskHandler} 的 PowerJob 版）。
 *
 * <p><b>调度方式的差异</b>：老项目用 xxl-job 的<b>分片广播 + 分片序号当页码</b>
 * （{@code XxlJobHelper.getShardIndex() + 1} 作为 pageNo），每台机器处理一页；
 * PowerJob 这里改成"每次取最早的一批（每批大小由任务参数决定）"：
 * 由于发放会把券的状态改成"发放中"，下一轮调度自然会取到下一批，不会重复也不会漏，
 * 而且不依赖分片配置，部署更简单。任务参数（jobParams）直接写正整数，例如 {@code 50}。</p>
 *
 * <p>注册方式：类上加 {@code @Component("couponIssueProcessor")}，在 PowerJob 控制台建一个
 * "处理器类型 = 内置Java处理器"的任务，处理器全限定名填本类即可（一个 Processor 类对应一个任务）。</p>
 */
@Slf4j
@Component("couponIssueProcessor")
@RequiredArgsConstructor
public class CouponIssueProcessor implements BasicProcessor {

    /** 任务参数缺省时每批处理的券数量 */
    private static final int DEFAULT_BATCH_SIZE = 20;

    private final ICouponService couponService;

    @Override
    public ProcessResult process(TaskContext context) {
        OmsLogger logger = context.getOmsLogger();
        // 1.解析任务参数：本批处理多少张券
        int size = parseSize(context.getJobParams(), logger);
        // 2.发放（业务逻辑在 Service 里，处理器只做参数解析与结果包装）
        try {
            int count = couponService.beginIssueByTask(size);
            logger.info("定时发放优惠券完成，本批发放 {} 张", count);
            return new ProcessResult(true, "本次发放优惠券 " + count + " 张");
        } catch (Exception e) {
            logger.error("定时发放优惠券失败", e);
            log.error("定时发放优惠券失败", e);
            return new ProcessResult(false, "执行失败：" + e.getMessage());
        }
    }

    private int parseSize(String jobParams, OmsLogger logger) {
        if (StringUtils.isBlank(jobParams)) {
            return DEFAULT_BATCH_SIZE;
        }
        try {
            int size = Integer.parseInt(jobParams.trim());
            return size <= 0 ? DEFAULT_BATCH_SIZE : size;
        } catch (NumberFormatException e) {
            logger.warn("任务参数不是合法数字，改用默认批大小 {}：{}", DEFAULT_BATCH_SIZE, jobParams);
            return DEFAULT_BATCH_SIZE;
        }
    }
}
