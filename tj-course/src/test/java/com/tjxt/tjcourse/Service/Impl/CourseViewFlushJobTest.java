package com.tjxt.tjcourse.Service.Impl;

import com.tjxt.tjcourse.Processor.CourseViewFlushJob;
import com.tjxt.tjcourse.Utils.CourseViewCounter;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.Mockito.*;

class CourseViewFlushJobTest {

    @Test
    void limitsBatchReadsAndKeepsFailedBatchesForRetry() {
        CourseViewCounter counter = mock(CourseViewCounter.class);
        CourseViewFlushService service = mock(CourseViewFlushService.class);
        when(counter.tryAcquireFlushLock()).thenReturn("owner");
        when(counter.pendingBatches(2)).thenReturn(Map.of("retry", "10|3", "ok", "20|4"));
        doThrow(new IllegalStateException("database unavailable")).when(service).apply("retry", 10L, 3L);

        new CourseViewFlushJob(counter, service, 2).flush();

        verify(counter).snapshotDirtyCounts(2);
        verify(service).apply("retry", 10L, 3L);
        verify(counter, never()).acknowledge("retry", "10|3");
        verify(counter).acknowledge("ok", "20|4");
        verify(counter).releaseFlushLock("owner");
    }
}
