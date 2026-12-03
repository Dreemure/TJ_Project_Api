package com.tjxt.tjlearning.Utils;

import lombok.Data;

import java.time.Duration;
import java.util.concurrent.Delayed;
import java.util.concurrent.TimeUnit;

/**
 * 承载进入延迟处理流程的任务数据。
 */
@Data
public class DelayTask<D> implements Delayed {

    private final D data;
    private final long deadlineNanos;

    /**
     * 初始化延迟任务所需的依赖与配置。
     *
     * @param data 要封装的业务数据
     * @param delayTime 传入的延迟时间
     */
    public DelayTask(D data, Duration delayTime) {
        this.data = data;
        this.deadlineNanos = System.nanoTime() + delayTime.toNanos();
    }

    @Override
    public long getDelay(TimeUnit unit) {
        return unit.convert(Math.max(0, deadlineNanos - System.nanoTime()), TimeUnit.NANOSECONDS);
    }

    @Override
    public int compareTo(Delayed o) {
        long l = getDelay(TimeUnit.NANOSECONDS) - o.getDelay(TimeUnit.NANOSECONDS);
        if(l > 0){
            return 1;
        }else if(l < 0){
            return -1;
        }else {
            return 0;
        }
    }

}

