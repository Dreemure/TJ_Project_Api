package com.tjxt.tjlearning.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tjxt.tjlearning.Entity.PointsRecord;
import com.tjxt.tjlearning.Mapper.PointsRecordMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.LocalDateTime;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PointsRecordServiceTest {
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void sumsOnlyCurrentUserWithinHalfOpenWeek() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), PointsRecord.class);
        PointsRecordMapper mapper = mock(PointsRecordMapper.class);
        PointsRecordServiceImpl service = new PointsRecordServiceImpl(mock(org.springframework.data.redis.core.StringRedisTemplate.class));
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        LocalDateTime begin = LocalDateTime.of(2026, 11, 2, 0, 0);
        LocalDateTime end = begin.plusWeeks(1);
        when(mapper.queryUserPointsByTypeAndDate(any())).thenReturn(23);
        assertEquals(23, service.queryPoints(7L, begin, end));
        ArgumentCaptor<QueryWrapper<PointsRecord>> captor = ArgumentCaptor.forClass((Class) QueryWrapper.class);
        verify(mapper).queryUserPointsByTypeAndDate(captor.capture());
        QueryWrapper<PointsRecord> query = captor.getValue();
        String sql = query.getSqlSegment();
        assertTrue(sql.contains("user_id ="));
        assertTrue(sql.contains("create_time >="));
        assertTrue(sql.contains("create_time <"));
        assertEquals(3, query.getParamNameValuePairs().size());
        assertTrue(query.getParamNameValuePairs().containsValue(7L));
        assertTrue(query.getParamNameValuePairs().containsValue(begin));
        assertTrue(query.getParamNameValuePairs().containsValue(end));
    }

    @Test
    void returnsZeroWhenNoPointsExist() {
        PointsRecordMapper mapper = mock(PointsRecordMapper.class);
        PointsRecordServiceImpl service = new PointsRecordServiceImpl(mock(org.springframework.data.redis.core.StringRedisTemplate.class));
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        LocalDateTime begin = LocalDateTime.of(2026, 11, 2, 0, 0);
        assertEquals(0, service.queryPoints(7L, begin, begin.plusWeeks(1)));
    }
}

