package com.tjxt.tjaigc.Support;

import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** 在每次外部调用前扣除一次额度，并记录模型返回的实际用量。 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AiUsage {
    private static final DefaultRedisScript<Long> CONSUME = new DefaultRedisScript<>("""
            local count = tonumber(redis.call('HGET', KEYS[1], 'calls') or '0')
            local used = tonumber(redis.call('HGET', KEYS[1], 'budget') or '0')
            if count >= tonumber(ARGV[1]) then return 0 end
            if used + tonumber(ARGV[3]) > tonumber(ARGV[4]) then return 0 end
            redis.call('HINCRBY', KEYS[1], 'calls', 1)
            redis.call('HINCRBY', KEYS[1], 'budget', ARGV[3])
            redis.call('EXPIREAT', KEYS[1], ARGV[2])
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;
    private final MeterRegistry metrics;
    private final AiProperties properties;

    /**
     * 检查并扣减当前用户的调用次数额度。
     *
     * @param operation 用于区分音频与其他模型调用的操作名称
     * @return 通过额度检查的当前用户 ID
     * @throws BadRequestException 当前用户当天的调用额度不足时
     */
    public long reserve(String operation) {
        return reserve(operation, 0);
    }

    /**
     * 在调用模型前检查并预留用量额度。
     *
     * @param operation 用于区分音频与其他模型调用的操作名称
     * @param estimate 预估消耗的 Token 数，参与每日额度校验
     * @return 通过额度检查的当前用户 ID
     * @throws BadRequestException 当前用户当天的调用或 Token 额度不足时
     */
    public long reserve(String operation, long estimate) {
        long userId = CurrentUser.id();
        LocalDate day = LocalDate.now(ZoneOffset.UTC);
        boolean audio = operation.equals("speech") || operation.equals("transcription");
        int limit = audio ? properties.getDailyAudioCalls() : properties.getDailyModelCalls();
        long expires = day.plusDays(1).atStartOfDay().toEpochSecond(ZoneOffset.UTC);
        Long allowed = redis.execute(CONSUME, List.of("aigc:quota:" + (audio ? "audio:" : "model:")
                + userId + ":" + day), String.valueOf(limit), String.valueOf(expires),
                String.valueOf(estimate), String.valueOf(audio ? 0 : properties.getDailyTokenBudget()));
        if (!Long.valueOf(1).equals(allowed)) {
            throw new BadRequestException(429, "今天的学习助手调用额度已用完");
        }
        return userId;
    }

    /**
     * 记录模型请求耗时，并按天累计用量。写入用量表失败时记录日志。
     *
     * @param userId 用户 ID
     * @param operation 调用类型，用于指标和每日用量分组
     * @param model 实际调用的模型名称，用于查找计费配置
     * @param result 调用结果标签
     * @param started 调用开始时由 {@code System.nanoTime()} 取得的时间
     * @param usage 模型返回的 Token 用量，没有上报时可为空
     */
    public void record(long userId, String operation, String model, String result, long started, JSONObject usage) {
        metrics.timer("aigc.provider.request", "operation", operation, "result", result)
                .record(System.nanoTime() - started, TimeUnit.NANOSECONDS);
        long input = usage == null ? 0 : Math.max(0, usage.getLongValue("prompt_tokens"));
        if (usage != null && operation.equals("embedding") && !usage.containsKey("prompt_tokens")) {
            input = Math.max(0, usage.getLongValue("total_tokens"));
        }
        long output = usage == null ? 0 : Math.max(0, usage.getLongValue("completion_tokens"));
        BigDecimal estimate = estimatedCost(model, usage, input, output);
        try {
            jdbc.update("""
                    INSERT INTO ai_usage_daily
                        (usage_day, user_id, operation, model, result, calls, input_tokens, output_tokens,
                         usage_reports, estimated_cny)
                    VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?, ?)
                    ON DUPLICATE KEY UPDATE calls = calls + 1, input_tokens = input_tokens + ?,
                        output_tokens = output_tokens + ?, usage_reports = usage_reports + ?,
                        estimated_cny = IF(? IS NULL, estimated_cny, COALESCE(estimated_cny, 0) + ?)
                    """, LocalDate.now(ZoneOffset.UTC), userId, operation, model, result,
                    input, output, usage == null ? 0 : 1, estimate, input, output, usage == null ? 0 : 1,
                    estimate, estimate);
        } catch (RuntimeException e) {
            log.warn("AI 调用统计暂未写入，operation={}", operation, e);
        }
    }

    private BigDecimal estimatedCost(String model, JSONObject usage, long input, long output) {
        var price = properties.getTokenPrices().get(model);
        if (usage == null || price == null || price.input() == null || price.output() == null
                || price.input().signum() < 0 || price.output().signum() < 0) return null;
        return price.input().multiply(BigDecimal.valueOf(input))
                .add(price.output().multiply(BigDecimal.valueOf(output))).movePointLeft(6);
    }

    /**
     * 读取指定用户近期的 AI 调用记录。
     *
     * @param userId 用户 ID
     * @return 最近七天按日期、操作、模型和结果汇总的用量记录
     */
    public List<Map<String, Object>> recent(long userId) {
        return jdbc.queryForList("""
                SELECT usage_day AS day, operation, model, result, calls,
                       input_tokens AS inputTokens, output_tokens AS outputTokens, usage_reports AS usageReports,
                       estimated_cny AS estimatedCny
                FROM ai_usage_daily WHERE user_id = ? AND usage_day >= ?
                ORDER BY usage_day DESC, operation, model, result
                """, userId, LocalDate.now(ZoneOffset.UTC).minusDays(6));
    }

    /**
     * 汇总所有用户最近七天的 AI 用量。
     *
     * @return 按日期、操作、模型和结果汇总的请求次数、Token 用量和估算费用
     */
    public List<Map<String, Object>> totals() {
        return jdbc.queryForList("""
                SELECT usage_day AS day, operation, model, result, SUM(calls) AS calls,
                       SUM(input_tokens) AS inputTokens, SUM(output_tokens) AS outputTokens,
                       SUM(usage_reports) AS usageReports, SUM(estimated_cny) AS estimatedCny
                FROM ai_usage_daily WHERE usage_day >= ?
                GROUP BY usage_day, operation, model, result
                ORDER BY usage_day DESC, operation, model, result
                """, LocalDate.now(ZoneOffset.UTC).minusDays(6));
    }

    /**
     * 查询被举报的助手回复。
     *
     * @return 符合条件的报表列表
     */
    public List<Map<String, Object>> reports() {
        return jdbc.queryForList("""
                SELECT m.message_id AS messageId, LEFT(m.content, 500) AS excerpt, s.updated_at AS updatedAt
                FROM chat_session s
                CROSS JOIN JSON_TABLE(s.messages, '$[*]' COLUMNS (
                    message_id CHAR(36) PATH '$.id',
                    content VARCHAR(12000) PATH '$.content',
                    feedback VARCHAR(10) PATH '$.feedback'
                )) AS m
                WHERE s.deleted=0 AND m.feedback='report'
                ORDER BY s.updated_at DESC LIMIT 50
                """);
    }
}
