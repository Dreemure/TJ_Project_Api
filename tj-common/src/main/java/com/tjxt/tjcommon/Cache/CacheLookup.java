package com.tjxt.tjcommon.Cache;

/**
 * 单次缓存查询结果。
 * <p>{@code hit=true, value=null} 表示命中了“数据不存在”的空值墓碑，
 * 并不表示缓存未命中。</p>
 */
public record CacheLookup<T>(boolean hit, T value) {

    public static <T> CacheLookup<T> hit(T value) {
        return new CacheLookup<>(true, value);
    }

    public static <T> CacheLookup<T> tombstone() {
        return new CacheLookup<>(true, null);
    }

    public static <T> CacheLookup<T> miss() {
        return new CacheLookup<>(false, null);
    }
}
