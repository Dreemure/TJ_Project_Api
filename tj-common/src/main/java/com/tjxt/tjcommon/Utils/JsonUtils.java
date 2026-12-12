package com.tjxt.tjcommon.Utils;

import com.alibaba.fastjson2.JSON;

import java.util.List;

/**
 * JSON 工具：统一走 fastjson2。
 * <p>只保留项目里实际用到的三个入口，调用方不需要感知底层实现。</p>
 */
public final class JsonUtils {

    private JsonUtils() {
    }

    /**
     * 对象转 JSON 字符串。
     */
    public static String toJsonStr(Object obj) {
        return JSON.toJSONString(obj);
    }

    /**
     * JSON 字符串转对象。
     */
    public static <T> T toBean(String json, Class<T> clazz) {
        return JSON.parseObject(json, clazz);
    }

    /**
     * JSON 数组字符串转 List。
     */
    public static <T> List<T> toList(String json, Class<T> clazz) {
        return JSON.parseArray(json, clazz);
    }
}

// 原实现（hutool）：
// public class JsonUtils extends JSONUtil {
//     private JsonUtils(){}
// }
