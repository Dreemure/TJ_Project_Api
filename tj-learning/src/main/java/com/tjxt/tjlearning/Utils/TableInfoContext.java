package com.tjxt.tjlearning.Utils;

/**
 * 管理表信息在当前上下文中的信息。
 */
public class TableInfoContext {
    private static final ThreadLocal<String> TL = new ThreadLocal<>();

    /**
     * 保存当前线程使用的动态表信息。
     *
     * @param info 传入的信息
     */
    public static void setInfo(String info) {
        TL.set(info);
    }

    /**
     * 读取当前线程已保存的动态表信息。
     *
     * @return 生成或查询得到的表信息上下文信息文本
     */
    public static String getInfo() {
        return TL.get();
    }

    /**
     * 清除当前线程保存的动态表信息。
     */
    public static void remove() {
        TL.remove();
    }
}