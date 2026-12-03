package com.tjxt.tjdata.Utils;

import com.tjxt.tjcommon.Utils.DateUtils;
import lombok.extern.slf4j.Slf4j;

/**
 * 提供数据工具相关的通用操作。
 */
@Slf4j
public class DataUtils {

    private DataUtils() {}

    /**
     * 读取数据工具版本。
     *
     * @param totalVersion 传入的总量版本
     * @return 该计算或查询得到的数值
     */
    public static int getVersion(int totalVersion) {
        return DateUtils.now().getDayOfMonth() % totalVersion;
    }
}
