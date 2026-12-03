package com.tjxt.tjcommon.Autoconfigure.Redisson.Enums;

import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

/**
 * 定义业务方法可选择的 Redisson 锁类型。
 */
public enum LockType {
    DEFAULT(){
        @Override
        public RLock getLock(RedissonClient redissonClient, String name) {
            return redissonClient.getLock(name);
        }
    },
    FAIR_LOCK(){
        @Override
        public RLock getLock(RedissonClient redissonClient, String name) {
            return redissonClient.getFairLock(name);
        }
    },
    READ_LOCK(){
        @Override
        public RLock getLock(RedissonClient redissonClient, String name) {
            return redissonClient.getReadWriteLock(name).readLock();
        }
    },
    WRITE_LOCK(){
        @Override
        public RLock getLock(RedissonClient redissonClient, String name) {
            return redissonClient.getReadWriteLock(name).writeLock();
        }
    },
    ;

    /**
     * 从 Redisson 获取当前类型的锁。
     *
     * @param redissonClient 用于访问redisson的依赖
     * @param name 传入的名称
     * @return r锁
     */
    public abstract RLock getLock(RedissonClient redissonClient, String name);
}
