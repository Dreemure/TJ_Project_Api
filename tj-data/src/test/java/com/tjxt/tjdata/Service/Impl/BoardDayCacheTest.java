package com.tjxt.tjdata.Service.Impl;

import com.tjxt.tjcommon.Utils.JsonUtils;
import com.tjxt.tjdata.Constants.DataTypeEnum;
import com.tjxt.tjdata.Service.Impl.IBoardServiceImpl.BoardDay;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BoardDayCacheTest {
    @Test
    void preservesUntrackedAndZeroVisitorCountsWhenReadingCache() {
        LocalDate date = LocalDate.of(2026, 11, 19);
        List<BoardDay> days = List.of(
                new BoardDay(date.minusDays(1), 12, 3000, 2, 1, 5, 2, null, 1),
                new BoardDay(date, 0, 0, 0, 0, 5, 0, 0L, 0));

        List<BoardDay> cached = JsonUtils.toList(JsonUtils.toJsonStr(days), BoardDay.class);

        assertEquals(days, cached);
        assertNull(cached.getFirst().value(DataTypeEnum.VISITOR_NUM));
        assertEquals(0d, cached.getLast().value(DataTypeEnum.VISITOR_NUM));
        assertEquals(15d, cached.getFirst().value(DataTypeEnum.CUSTOMER_UNIT_PRICE));
    }
}
