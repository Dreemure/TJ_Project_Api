package com.tjxt.tjlearning.Processor;

import com.tjxt.tjlearning.Service.IPointsBoardSeasonService;
import com.tjxt.tjlearning.Service.IPointsBoardService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.BasicProcessor;
import tech.powerjob.worker.log.OmsLogger;

import java.time.LocalDateTime;

/**
 * 为积分榜结果创建赛季数据表。
 */
@Component("createTableJob")   // Bean 名 = 控制台 processorInfo
@RequiredArgsConstructor
public class CreatePointsBoardTableJob implements BasicProcessor {

    private final IPointsBoardSeasonService seasonService;
    private final IPointsBoardService pointsBoardService;

    @Override
    public ProcessResult process(TaskContext context) {
        OmsLogger logger = context.getOmsLogger();
        try {
            // 1.获取上月时间
            LocalDateTime time = LocalDateTime.now().minusMonths(1);
            // 2.查询赛季id
            Integer season = seasonService.querySeasonByTime(time);
            if (season == null) {
                logger.info("赛季不存在，无需创建表, time={}", time);
                return new ProcessResult(true, "赛季不存在");
            }
            // 3.创建表
            pointsBoardService.createPointsBoardTableBySeason(season);
            logger.info("创建积分榜表成功, season={}", season);
            return new ProcessResult(true, "创建成功");
        } catch (Exception e) {
            logger.error("创建积分榜表失败", e);
            return new ProcessResult(false, e.getMessage());
        }
    }
}
