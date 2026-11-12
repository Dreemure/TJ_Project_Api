package com.tjxt.tjcourse.Service.Impl;

import com.tjxt.tjcourse.Mapper.CourseMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseViewFlushServiceTest {

    @Mock
    private CourseMapper courseMapper;

    @InjectMocks
    private CourseViewFlushService service;

    @Test
    void appliesNewBatchOnce() {
        when(courseMapper.insertViewFlushLog("batch-1", 10L, 3L)).thenReturn(1);
        when(courseMapper.incrementViewCount(10L, 3L)).thenReturn(1);

        service.apply("batch-1", 10L, 3L);

        verify(courseMapper).insertViewFlushLog("batch-1", 10L, 3L);
        verify(courseMapper).incrementViewCount(10L, 3L);
    }

    @Test
    void skipsAlreadyRecordedBatchWithoutIncrementingAgain() {
        when(courseMapper.insertViewFlushLog("batch-1", 10L, 3L)).thenReturn(0);

        service.apply("batch-1", 10L, 3L);

        verify(courseMapper).insertViewFlushLog("batch-1", 10L, 3L);
        verify(courseMapper, never()).incrementViewCount(10L, 3L);
    }
}
