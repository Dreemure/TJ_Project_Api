package com.tjxt.tjlearning.Processor;

import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.DateUtils;
import com.tjxt.tjlearning.Constants.RedisConstants;
import com.tjxt.tjlearning.Entity.PointsBoard;
import com.tjxt.tjlearning.Service.IPointsBoardSeasonService;
import com.tjxt.tjlearning.Service.IPointsBoardService;
import com.tjxt.tjlearning.Utils.TableInfoContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.BasicProcessor;
import tech.powerjob.worker.log.OmsLogger;

import java.time.LocalDateTime;
import java.util.List;

import static com.tjxt.tjlearning.Constants.LearningConstants.POINTS_BOARD_TABLE_PREFIX;

/**
 * 汇总 Redis 中的积分榜数据并写入数据库。
 */
@Component("savePointsBoard2DB")
@RequiredArgsConstructor
public class SavePointsBoard2DBJob implements BasicProcessor {

    private final IPointsBoardSeasonService seasonService;
    private final IPointsBoardService pointsBoardService;

    @Override
    public ProcessResult process(TaskContext context) {
        OmsLogger logger = context.getOmsLogger();

        // 1. 解析 jobParams 获取分片信息
        String jobParams = context.getJobParams(); // 例如 "0=0,1=1,2=2"
        int index = 0;
        int total = 1;
        if (jobParams != null && !jobParams.isBlank()) {
            String[] shards = jobParams.split(",");
            total = shards.length;
            // 当前 worker 对应的分片索引，需要根据 worker 的某种标识来确定
            // 广播模式下，每个 worker 收到的是完整的 jobParams，
            // 你需要自己决定当前 worker 该处理哪个分片。
            // 常见做法：用 worker 的 IP 或 hostname 做哈希取模，或依赖 PowerJob 的 taskName 来区分。
        }

        // 2. 后续业务逻辑不变
        LocalDateTime time = LocalDateTime.now().minusMonths(1);
        Integer season = seasonService.querySeasonByTime(time);
        if (season == null) {
            logger.info("赛季不存在，跳过");
            return new ProcessResult(true, "赛季不存在");
        }
        TableInfoContext.setInfo(POINTS_BOARD_TABLE_PREFIX + season);

        try {
            String key = RedisConstants.POINTS_BOARD_KEY_PREFIX
                    + time.format(DateUtils.POINTS_BOARD_SUFFIX_FORMATTER);

            int pageNo = index + 1;
            int pageSize = 10;

            while (true) {
                List<PointsBoard> boardList =
                        pointsBoardService.queryCurrentBoardList(key, pageNo, pageSize);
                if (CollUtils.isEmpty(boardList)) {
                    break;
                }
                boardList.forEach(b -> {
                    b.setId(b.getRank().longValue());
                    b.setRank(null);
                });
                pointsBoardService.saveBatch(boardList);
                pageNo += total;
            }
            logger.info("分片 {} 处理完成", index);
            return new ProcessResult(true, "处理成功");
        } catch (Exception e) {
            logger.error("保存积分榜失败", e);
            return new ProcessResult(false, e.getMessage());
        } finally {
            TableInfoContext.remove();
        }
    }
}
