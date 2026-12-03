package com.tjxt.tjlearning.Processor;

import com.tjxt.tjcommon.Utils.DateUtils;
import com.tjxt.tjlearning.Constants.RedisConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tech.powerjob.worker.core.processor.ProcessResult;
import tech.powerjob.worker.core.processor.TaskContext;
import tech.powerjob.worker.core.processor.sdk.BasicProcessor;
import tech.powerjob.worker.log.OmsLogger;

import java.time.LocalDateTime;

/**
 * 清理已处理赛季留在 Redis 中的积分榜数据。
 */
@Component("clearPointsBoardFromRedis")
@RequiredArgsConstructor
public class ClearPointsBoardFromRedisJob implements BasicProcessor {

    private final StringRedisTemplate redisTemplate;

    @Override
    public ProcessResult process(TaskContext context) {
        OmsLogger logger = context.getOmsLogger();
        try {
            LocalDateTime time = LocalDateTime.now().minusMonths(1);
            String key = RedisConstants.POINTS_BOARD_KEY_PREFIX
                    + time.format(DateUtils.POINTS_BOARD_SUFFIX_FORMATTER);
            redisTemplate.unlink(key);
            logger.info("清理 Redis 积分榜成功, key={}", key);
            return new ProcessResult(true, "清理成功");
        } catch (Exception e) {
            logger.error("清理 Redis 积分榜失败", e);
            return new ProcessResult(false, e.getMessage());
        }
    }
}
