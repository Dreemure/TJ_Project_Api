package com.tjxt.tjdata.Service.Impl;

import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.JsonUtils;
import com.tjxt.tjdata.Constants.RedisConstants;
import com.tjxt.tjdata.Model.Dto.Top10DataSetDTO;
import com.tjxt.tjdata.Model.Po.CourseInfo;
import com.tjxt.tjdata.Model.Vo.Top10DataVO;
import com.tjxt.tjdata.Service.ITop10Service;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;

/**
 * 实现前十业务的查询与处理流程。
 */
@Service
@RequiredArgsConstructor
public class ITop10ServiceImpl implements ITop10Service {
    private static final RowMapper<CourseInfo> COURSE_ROW = (row, index) -> {
        CourseInfo course = new CourseInfo();
        course.setName(row.getString("name"));
        course.setCategory(row.getString("category"));
        course.setNewStuNum(row.getInt("student_count"));
        course.setOrderAmount(row.getDouble("paid_amount_cents"));
        return course;
    };

    private final StringRedisTemplate redisTemplate;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public Top10DataVO getTop10Data() {
        String snapshot = redisTemplate.opsForValue().get(RedisConstants.KEY_TOP10 + "0");
        Top10DataVO result = new Top10DataVO();
        if (snapshot != null) {
            List<CourseInfo> rows = JsonUtils.toList(snapshot, CourseInfo.class);
            result.setHot(rows.stream().filter(row -> row.getNewStuNum() != null && row.getNewStuNum() > 0)
                    .sorted(Comparator.comparing(CourseInfo::getNewStuNum).reversed()).limit(10).toList());
            result.setHotSales(rows.stream().filter(row -> row.getOrderAmount() != null && row.getOrderAmount() > 0)
                    .sorted(Comparator.comparing(CourseInfo::getOrderAmount).reversed()).limit(10).toList());
            return result;
        }

        String cached = redisTemplate.opsForValue().get(RedisConstants.KEY_TOP10_AGGREGATE);
        if (cached != null) {
            return JsonUtils.toBean(cached, Top10DataVO.class);
        }

        result.setHot(jdbcTemplate.query("""
                SELECT name, category, student_count, paid_amount_cents FROM dashboard_course_totals
                WHERE student_count > 0 ORDER BY student_count DESC, course_id LIMIT 10
                """, COURSE_ROW));
        result.setHotSales(jdbcTemplate.query("""
                SELECT name, category, student_count, paid_amount_cents FROM dashboard_course_totals
                WHERE paid_amount_cents > 0 ORDER BY paid_amount_cents DESC, course_id LIMIT 10
                """, COURSE_ROW));
        redisTemplate.opsForValue().set(RedisConstants.KEY_TOP10_AGGREGATE,
                JsonUtils.toJsonStr(result), Duration.ofSeconds(30));
        return result;
    }

    @Override
    public void setTop10Data(Top10DataSetDTO top10DataSetDTO) {
        String key = RedisConstants.KEY_TOP10 + top10DataSetDTO.getVersion();
        List<CourseInfo> rows = BeanUtils.copyList(top10DataSetDTO.getData(), CourseInfo.class);
        redisTemplate.opsForValue().set(key, JsonUtils.toJsonStr(rows));
    }
}
