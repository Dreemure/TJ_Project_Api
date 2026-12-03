package com.tjxt.tjcommon.Autoconfigure.Mq;

import com.alibaba.fastjson2.JSON;
import org.jspecify.annotations.NonNull;
import org.springframework.core.ResolvableType;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.converter.AbstractMessageConverter;
import org.springframework.util.MimeType;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;

/**
 * Spring Cloud Stream 的 Fastjson2 消息转换器，支持泛型类型提示。
 * <p>MQ 保留 Long 数字；HTTP 的大整数兼容规则由 Fastjson2Config 单独配置。
 */
public class Fastjson2MessageConverter extends AbstractMessageConverter {

    /**
     * 初始化Fastjson2消息转换器。
     */
    public Fastjson2MessageConverter() {
        super(new MimeType("application", "json", StandardCharsets.UTF_8));
    }

    /**
     * 所有类型都交给 fastjson2：MQ 载荷都是 POJO / 集合 / 标量，不需要按类型挑转换器。
     * @param clazz 目标Java类型
     * @return 本次条件判断的结果
     */
    @Override
    protected boolean supports(@NonNull Class<?> clazz) {
        return true;
    }

    @Override
    protected Object convertFromInternal(Message<?> message, @NonNull Class<?> targetClass, Object conversionHint) {
        Object payload = message.getPayload();
        if (targetClass.isInstance(payload)) {
            // 已经是目标类型（例如测试 binder 直接投递对象），无需反序列化
            return payload;
        }
        byte[] bytes = payload instanceof byte[] b ? b : payload.toString().getBytes(StandardCharsets.UTF_8);
        return JSON.parseObject(bytes, resolveType(targetClass, conversionHint));
    }

    @Override
    protected Object convertToInternal(@NonNull Object payload, MessageHeaders headers, Object conversionHint) {
        return JSON.toJSONBytes(payload);
    }

    /**
     * 解析目标类型：优先用框架给的泛型提示，拿不到再退回裸类型。
     */
    private Type resolveType(Class<?> targetClass, Object conversionHint) {
        if (conversionHint instanceof ResolvableType resolvableType) {
            resolvableType.getType();
            return resolvableType.getType();
        }
        return targetClass;
    }
}
