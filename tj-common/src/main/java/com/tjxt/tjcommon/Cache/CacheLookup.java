package com.tjxt.tjcommon.Cache;

/**
 * 单次缓存查询结果。
 * <p>{@code hit=true, value=null} 表示命中了“数据不存在”的空值墓碑，
 * 并不表示缓存未命中。</p>
 *
 * @param hit 是否命中缓存，空值墓碑也算命中
 * @param value 缓存值，命中空值墓碑或未命中时为 {@code null}
 * @param <T> 缓存值类型
 */
public record CacheLookup<T>(boolean hit, T value) {

    /**
     * 创建正常值的缓存命中结果，调用方可以直接使用缓存值。
     *
     * @param value 从缓存读取的正常值
     * @param <T> 缓存值类型
     * @return 包含该值的命中结果
     */
    public static <T> CacheLookup<T> hit(T value) {
        return new CacheLookup<>(true, value);
    }

    /**
     * 创建空值墓碑的命中结果，表示缓存已记录该数据不存在。
     *
     * @param <T> 缓存值类型
     * @return 值为 {@code null} 的命中结果，读穿查询可直接返回空值
     */
    public static <T> CacheLookup<T> tombstone() {
        return new CacheLookup<>(true, null);
    }

    /**
     * 创建缓存未命中结果，表示缓存中没有可用答案。
     *
     * @param <T> 缓存值类型
     * @return 值为 {@code null} 的未命中结果，读穿查询可继续访问数据源
     */
    public static <T> CacheLookup<T> miss() {
        return new CacheLookup<>(false, null);
    }
}
