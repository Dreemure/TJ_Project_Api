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
 * 基于 fastjson2 的 Spring Messaging 消息转换器（MQ 消息体专用）。
 *
 * <p><b>为什么需要它</b>：Spring Cloud Stream 默认用 Jackson 做 {@code application/json} 的编解码，
 * 而本项目 HTTP 层已经统一成 fastjson2（见 {@code Mvc.Fastjson2Config}）。
 * 按 SCSt 官方机制，只要把自定义 {@code org.springframework.messaging.converter.MessageConverter}
 * 注册成 Bean，它就会被插到转换器栈的<b>最前面</b>并优先命中，从而覆盖内置的 Jackson 实现，
 * 让 MQ 与 HTTP 两层的 JSON 行为一致。</p>
 *
 * <p><b>泛型与转换提示</b>：{@code AbstractMessageConverter} 实现了 {@code SmartMessageConverter}，
 * 框架在知道目标类型时会通过 {@code conversionHint} 传入 {@link ResolvableType}。
 * 本类优先使用该提示，这样 {@code List<XxxDTO>} 这类泛型载荷也能被正确反序列化
 * （只拿 {@code targetClass} 会退化成 {@code List<JSONObject>}）。</p>
 *
 * <p><b>与 HTTP 层的一处有意差异</b>：HTTP 层开了 {@code WriteLongAsString}（规避前端 JS 精度问题），
 * MQ 的消息体只在服务端之间流转、没有这个顾虑，因此这里用 fastjson2 默认行为，
 * Long 仍然是 JSON number。</p>
 *
 * <p><b>注意</b>：本转换器只作用于 Spring Cloud Stream 的消息编解码，
 * 不影响 {@code RestClient}/{@code HttpMessageConverter} 那条链路。</p>
 */
public class Fastjson2MessageConverter extends AbstractMessageConverter {

    public Fastjson2MessageConverter() {
        super(new MimeType("application", "json", StandardCharsets.UTF_8));
    }

    /**
     * 所有类型都交给 fastjson2：MQ 载荷都是 POJO / 集合 / 标量，不需要按类型挑转换器。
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
