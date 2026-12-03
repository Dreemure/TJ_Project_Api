package com.tjxt.tjdata.Service.Impl;

import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.JsonUtils;
import com.tjxt.tjdata.Constants.RedisConstants;
import com.tjxt.tjdata.Model.Dto.TodayDataDTO;
import com.tjxt.tjdata.Model.Po.TodayDataInfo;
import com.tjxt.tjdata.Model.Vo.TodayDataVO;
import com.tjxt.tjdata.Service.ITodayDataService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;

/**
 * 实现今日数据业务的查询与处理流程。
 */
@Service
@RequiredArgsConstructor
public class ITodayDataServiceImpl implements ITodayDataService {

    private static final ZoneId REPORT_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Duration AGGREGATE_TTL = Duration.ofSeconds(30);
    private static final String CURRENT_SNAPSHOT_KEY = RedisConstants.KEY_TODAY + "0";

    private final StringRedisTemplate redisTemplate;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public TodayDataVO get() {
        TodayDataVO snapshot = readSnapshot(CURRENT_SNAPSHOT_KEY);
        if (snapshot == null) {
            return getAggregate();
        }
        if (snapshot.getVisits() == null || snapshot.getOrderAmount() == null
                || snapshot.getOrderNum() == null || snapshot.getStuNewNum() == null) {
            TodayDataVO aggregate = getAggregate();
            snapshot.setVisits(Objects.requireNonNullElse(snapshot.getVisits(), aggregate.getVisits()));
            snapshot.setOrderAmount(Objects.requireNonNullElse(snapshot.getOrderAmount(), aggregate.getOrderAmount()));
            snapshot.setOrderNum(Objects.requireNonNullElse(snapshot.getOrderNum(), aggregate.getOrderNum()));
            snapshot.setStuNewNum(Objects.requireNonNullElse(snapshot.getStuNewNum(), aggregate.getStuNewNum()));
        }
        return snapshot;
    }

    private TodayDataVO readSnapshot(String key) {
        String json = redisTemplate.opsForValue().get(key);
        return json == null ? null : JsonUtils.toBean(json, TodayDataVO.class);
    }

    private TodayDataVO getAggregate() {
        String key = RedisConstants.KEY_TODAY_AGGREGATE + LocalDate.now(REPORT_ZONE);
        TodayDataVO cached = readSnapshot(key);
        if (cached != null) {
            return cached;
        }
        TodayDataVO aggregate = jdbcTemplate.queryForObject("""
                SELECT visit_count, order_amount_cents, order_count, new_student_count
                FROM today_metrics
                """, (row, index) -> {
            TodayDataVO today = new TodayDataVO();
            today.setVisits(row.getLong("visit_count") / 10_000d);
            today.setOrderAmount(row.getLong("order_amount_cents") / 1_000_000d);
            today.setOrderNum(row.getInt("order_count"));
            today.setStuNewNum(row.getInt("new_student_count"));
            return today;
        });
        redisTemplate.opsForValue().set(key, JsonUtils.toJsonStr(aggregate), AGGREGATE_TTL);
        return aggregate;
    }

    @Override
    public void set(TodayDataDTO todayDataDTO) {
        String key = RedisConstants.KEY_TODAY + todayDataDTO.getVersion();
        TodayDataInfo todayDataInfo = BeanUtils.toBean(todayDataDTO, TodayDataInfo.class);
        String json = JsonUtils.toJsonStr(todayDataInfo);
        if (CURRENT_SNAPSHOT_KEY.equals(key)) {
            ZonedDateTime now = ZonedDateTime.now(REPORT_ZONE);
            ZonedDateTime nextDay = now.toLocalDate().plusDays(1).atStartOfDay(REPORT_ZONE);
            redisTemplate.opsForValue().set(key, json, Duration.between(now, nextDay));
        } else {
            redisTemplate.opsForValue().set(key, json);
        }
    }
}
