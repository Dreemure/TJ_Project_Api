package com.tjxt.tjcommon.Utils;

/**
 * 用于动态表名参数传递（ThreadLocal 上下文）。
 * 使用完请务必调用 {@link #clear()} 清理，避免线程复用污染。
 */
public class TableNameContext {

    private static final ThreadLocal<String> YEAR_HOLDER = new ThreadLocal<>();

    /**
     * 为当前线程设置动态表名使用的年份。
     *
     * @param year 动态表名使用的年份
     */
    public static void setYear(String year) {
        YEAR_HOLDER.set(year);
    }

    /**
     * 读取当前线程动态表名使用的年份。
     *
     * @return 生成或查询得到的year文本
     */
    public static String getYear() {
        return YEAR_HOLDER.get();
    }

    /**
     * 清除当前线程的动态表名年份。
     */
    public static void clear() {
        YEAR_HOLDER.remove();
    }
}
