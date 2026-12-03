package com.tjxt.tjcommon.Autoconfigure.Mvc.Converter;

import com.alibaba.fastjson2.support.spring6.http.converter.FastJsonHttpMessageConverter;
import com.tjxt.tjcommon.Utils.WebUtils;
import jakarta.annotation.Nonnull;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.HttpMessageNotWritableException;

import java.io.IOException;
import java.util.List;

/**
 * 响应包装消息转换器
 * 职责：仅在网关请求下，将响应体通过 Fastjson2 序列化并写入输出流（不处理读操作）。
 * 使用：作为 Spring MVC 的 HttpMessageConverter，由 MvcConfig 注入 FastJsonHttpMessageConverter 实例。
 * 注意：通过 canWrite 判断是否为网关请求，仅当为真时才执行序列化。
 */
public class WrapperResponseMessageConverter implements HttpMessageConverter<Object> {
    private final FastJsonHttpMessageConverter delegate;

    /**
     * 构造器：注入 FastJson 消息转换器作为实际执行序列化/反序列化的委托对象。
     * <p>构造完成后，本实例会将所有实际的读写操作委托给传入的 FastJson 转换器。
     * @param fastJsonHttpMessageConverter 实际执行序列化/反序列化的 FastJson 转换器，不能为 null
     */
    public WrapperResponseMessageConverter(FastJsonHttpMessageConverter fastJsonHttpMessageConverter) {
        this.delegate = fastJsonHttpMessageConverter;
    }

    /**
     * 是否支持读取：固定返回 false，表示本转换器只负责写响应，不处理请求体读取。
     * @param clazz 目标Java类型
     * @param mediaType 请求或响应的媒体类型
     * @return 本次条件判断的结果
     */
    @Override
    public boolean canRead(@Nonnull Class<?> clazz, MediaType mediaType) {
        return false;  // 不支持读操作
    }

    /**
     * 是否支持写入：仅当当前是网关请求，且委托转换器也支持写入时，才返回 true。
     * @param clazz 目标Java类型
     * @param mediaType 请求或响应的媒体类型
     * @return 本次条件判断的结果
     */
    @Override
    public boolean canWrite(@Nonnull Class<?> clazz, MediaType mediaType) {
        return WebUtils.isGatewayRequest() && delegate.canWrite(clazz, mediaType);
    }

    /**
     * 获取支持的媒体类型：直接委托给 FastJsonHttpMessageConverter。
     * @return 媒资类型列表
     */
    @Override
    @Nonnull
    public List<MediaType> getSupportedMediaTypes() {
        return delegate.getSupportedMediaTypes();
    }

    /**
     * 读取请求体：虽然 canRead 返回 false，但这里仍委托给 FastJson 转换器实现。
     * @param clazz 目标Java类型
     * @param inputMessage 传入的输入消息
     * @return 本次操作返回的业务值
     * @throws IOException 读写请求内容或底层流失败时
     * @throws HttpMessageNotReadableException 发生该类型的底层操作失败时
     */
    @Override
    @Nonnull
    public Object read(@Nonnull Class<?> clazz, @Nonnull HttpInputMessage inputMessage)
            throws IOException, HttpMessageNotReadableException {
        return delegate.read(clazz, inputMessage);
    }

    /**
     * 写入响应体：直接委托给 FastJson 转换器，将对象序列化并写入输出流。
     * @param o 交给响应转换器序列化的业务值
     * @param contentType 传入的内容类型
     * @param outputMessage 传入的输出消息
     * @throws IOException 读写请求内容或底层流失败时
     * @throws HttpMessageNotWritableException 发生该类型的底层操作失败时
     */
    @Override
    public void write(@Nonnull Object o, MediaType contentType, @Nonnull HttpOutputMessage outputMessage)
            throws IOException, HttpMessageNotWritableException {
        delegate.write(o, contentType, outputMessage);
    }
}
