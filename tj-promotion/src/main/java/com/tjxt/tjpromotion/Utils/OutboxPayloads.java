package com.tjxt.tjpromotion.Utils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * outbox 事件 payload 的有序 Map 构造器。
 *
 * <p>约定写法是 {@code JSON.toJSONString(Map.of(...))}，但 {@code Map.of} 只要有一对
 * key/value 为 null 就会抛 {@link NullPointerException}：兑换码序列号（手动领取时为 null）、
 * 券模板的 {@code totalNum/issueBeginTime/issueEndTime} 在库里都可空。这里换成"跳过 null 值"
 * 的 LinkedHashMap（字段顺序固定、序列化仍交给 fastjson2 的 {@code JSON.toJSONString}），
 * 输出仍是同一个 JSON 对象，只是缺省字段不出现。</p>
 */
public final class OutboxPayloads {

    private OutboxPayloads() {
    }

    /**
     * 按 key/value 顺序构造 payload，值为 null 的字段直接省略。
     *
     * @param keyValues 交替出现的 key（必须是 String）与 value
     * @return 按传入顺序排列的 payload
     * @throws IllegalArgumentException key/value 数量不是偶数时
     */
    public static Map<String, Object> of(Object... keyValues) {
        if (keyValues == null || keyValues.length % 2 != 0) {
            throw new IllegalArgumentException("outbox payload 需要成对传入 key/value，实际长度："
                    + (keyValues == null ? 0 : keyValues.length));
        }
        Map<String, Object> payload = new LinkedHashMap<>(keyValues.length);
        for (int i = 0; i < keyValues.length; i += 2) {
            if (keyValues[i + 1] != null) {
                payload.put((String) keyValues[i], keyValues[i + 1]);
            }
        }
        return payload;
    }
}
