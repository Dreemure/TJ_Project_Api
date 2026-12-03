package com.tjxt.tjdata.Service.Impl;

import com.tjxt.tjcommon.Constants.PortalVisitorMetrics;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.JsonUtils;
import com.tjxt.tjcommon.Utils.NumberUtils;
import com.tjxt.tjdata.Constants.DataTypeEnum;
import com.tjxt.tjdata.Model.Dto.BoardDataSetDTO;
import com.tjxt.tjdata.Model.Vo.AxisVO;
import com.tjxt.tjdata.Model.Vo.EchartsVO;
import com.tjxt.tjdata.Model.Vo.SerierVO;
import com.tjxt.tjdata.Service.IBoardService;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static com.tjxt.tjdata.Constants.RedisConstants.KEY_BOARD_AGGREGATE;
import static com.tjxt.tjdata.Constants.RedisConstants.KEY_BOARD_DATA;

/**
 * 实现榜单业务的查询与处理流程。
 */
@Service
@RequiredArgsConstructor
public class IBoardServiceImpl implements IBoardService {
    private static final int DAYS = 15;
    private static final DateTimeFormatter AXIS_DATE = DateTimeFormatter.ofPattern("MM.dd");

    private final StringRedisTemplate redisTemplate;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public EchartsVO boardData(List<Integer> types) {
        List<DataTypeEnum> metrics = types.stream().map(DataTypeEnum::get).toList();
        if (metrics.isEmpty() || metrics.size() > 9 || metrics.contains(DataTypeEnum.NULL)) {
            throw new BadRequestException("指标类型必须为 1–9");
        }

        List<BoardDay> days = loadDays(LocalDate.now(PortalVisitorMetrics.REPORT_ZONE));
        List<AxisVO> yAxis = new ArrayList<>(metrics.size());
        List<SerierVO> series = new ArrayList<>(metrics.size());

        for (DataTypeEnum metric : metrics) {
            List<Double> points = days.stream().map(day -> day.value(metric)).toList();
            Object snapshot = redisTemplate.opsForHash().get(KEY_BOARD_DATA + "0", metric.getType().toString());
            if (snapshot instanceof String json) {
                List<Double> previousDays = JsonUtils.toList(json, Double.class);
                if (previousDays.size() == DAYS) {
                    // 原有 Redis 写入接口保存的是此前 15 个完整业务日。
                    List<Double> currentWindow = new ArrayList<>(previousDays.subList(1, DAYS));
                    currentWindow.add(points.getLast());
                    points = currentWindow;
                }
            }

            var summary = points.stream().filter(Objects::nonNull)
                    .mapToDouble(Double::doubleValue).summaryStatistics();
            boolean hasValues = summary.getCount() > 0;
            series.add(new SerierVO(metric.nameWithUnit(), metric.getAxisType(), points,
                    hasValues ? summary.getMax() + metric.getUnit() : null,
                    hasValues ? summary.getMin() + metric.getUnit() : null));
            yAxis.add(AxisVO.builder()
                    .type(AxisVO.TYPE_VALUE)
                    .average(hasValues ? NumberUtils.setScale(summary.getAverage()) : null)
                    .min(0d)
                    .max(hasValues && summary.getMax() > 0 ? summary.getMax() : null)
                    .build());
        }

        EchartsVO result = new EchartsVO();
        result.setXAxis(List.of(AxisVO.builder().type(AxisVO.TYPE_CATEGORY)
                .data(days.stream().map(day -> day.getDate().format(AXIS_DATE)).toList()).build()));
        result.setYAxis(yAxis);
        result.setSeries(series);
        return result;
    }

    private List<BoardDay> loadDays(LocalDate today) {
        String key = KEY_BOARD_AGGREGATE + today;
        String cached = redisTemplate.opsForValue().get(key);
        if (cached != null) {
            return JsonUtils.toList(cached, BoardDay.class);
        }

        String trackedSince = redisTemplate.opsForValue().get(PortalVisitorMetrics.TRACKING_START_KEY);
        LocalDate trackingStart = trackedSince == null ? null : LocalDate.parse(trackedSince);
        List<BoardDay> days = jdbcTemplate.query("""
                SELECT report_day, visits, order_amount_cents, order_count, new_students,
                       total_students, student_logins, purchases
                FROM dashboard_daily ORDER BY report_day
                """, (row, index) -> {
            LocalDate day = row.getObject("report_day", LocalDate.class);
            Long visitors = trackingStart == null || day.isBefore(trackingStart)
                    ? null : redisTemplate.opsForSet().size(PortalVisitorMetrics.dayKey(day));
            return new BoardDay(day, row.getLong("visits"), row.getLong("order_amount_cents"),
                    row.getLong("order_count"), row.getLong("new_students"),
                    row.getLong("total_students"), row.getLong("student_logins"), visitors,
                    row.getLong("purchases"));
        });
        redisTemplate.opsForValue().set(key, JsonUtils.toJsonStr(days), Duration.ofSeconds(30));
        return days;
    }

    @Override
    public void setBoardData(BoardDataSetDTO boardDataSetDTO) {
        String key = KEY_BOARD_DATA + boardDataSetDTO.getVersion();
        redisTemplate.opsForHash().put(key, boardDataSetDTO.getType().toString(),
                JsonUtils.toJsonStr(boardDataSetDTO.getData()));
    }

    /**
     * 承载经营看板按天统计的数据。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BoardDay {
        private LocalDate date;
        private long visits;
        private long orderAmountCents;
        private long orderCount;
        private long newStudents;
        private long totalStudents;
        private long studentLogins;
        private Long visitors;
        private long purchases;

        Double value(DataTypeEnum metric) {
            return switch (metric) {
                case VISITS -> (double) visits;
                case ORDER_AMOUNT -> orderAmountCents / 100d;
                case ORDER_NUM -> (double) orderCount;
                case STU_NEW_NUM -> (double) newStudents;
                case CUSTOMER_UNIT_PRICE -> orderCount == 0 ? 0d : NumberUtils.setScale(orderAmountCents / 100d / orderCount);
                case STU_TOTAL_NUM -> (double) totalStudents;
                case DAILY_LIVING_NUM -> (double) studentLogins;
                case VISITOR_NUM -> visitors == null ? null : visitors.doubleValue();
                case PURCHASE_NUM -> (double) purchases;
                case NULL -> null;
            };
        }
    }
}
