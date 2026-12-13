package com.tjxt.tjcommon.Autoconfigure.Mvc.Converter;

import com.alibaba.fastjson2.support.spring6.http.converter.FastJsonHttpMessageConverter;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.lang.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Type;

/**
 * 在 FastJsonHttpMessageConverter 的基础上，对 {@code byte[]} 响应体直接写字节。
 *
 * <p>fastjson2 的转换器声明自己支持任意媒体类型（{@code MediaType.ALL}），
 * 而 Spring MVC 会优先选中它。若响应体是 {@code byte[]}，fastjson2 默认会序列化成
 * {@code [35, 32, ...]} 这样的 JSON 数组——Actuator 的
 * {@code /actuator/prometheus}（响应体是 {@code byte[]}）因此无法被 Prometheus 解析，
 * 文件下载也会被破坏。</p>
 *
 * <p>这里只对写响应时的 {@code byte[]} 做旁路：直接把原始字节写进响应流，
 * 其余类型（JSON 读写、读请求）行为保持不变。此前用 {@code outbox-metrics-relay}
 * 在集群里做兼容层，属于绕行；有了本类即可直连。</p>
 */
public class TjFastJsonHttpMessageConverter extends FastJsonHttpMessageConverter {

    /**
     * 写响应入口：字节数组走原始输出，不交给 fastjson 序列化。
     *
     * @param object        响应体
     * @param type          响应体泛型类型
     * @param contentType   响应媒体类型
     * @param outputMessage 响应输出
     * @throws IOException                    写失败
     * @throws HttpMessageNotWritableException 其余写失败
     */
    @Override
    public void write(Object object, @Nullable Type type, @Nullable MediaType contentType,
                      HttpOutputMessage outputMessage) throws IOException, HttpMessageNotWritableException {
        if (object instanceof byte[] bytes) {
            writeBytes(bytes, outputMessage);
            return;
        }
        super.write(object, type, contentType, outputMessage);
    }

    /**
     * 兼容单类型写路径（{@code AbstractHttpMessageConverter.write}）。
     *
     * @param object        响应体
     * @param outputMessage 响应输出
     * @throws IOException 写失败
     */
    @Override
    protected void writeInternal(Object object, HttpOutputMessage outputMessage) throws IOException {
        if (object instanceof byte[] bytes) {
            writeBytes(bytes, outputMessage);
            return;
        }
        super.writeInternal(object, outputMessage);
    }

    /**
     * 把字节数组原样写进响应。
     *
     * @param bytes         原始字节
     * @param outputMessage 响应输出
     * @throws IOException 写失败
     */
    private static void writeBytes(byte[] bytes, HttpOutputMessage outputMessage) throws IOException {
        try (OutputStream out = outputMessage.getBody()) {
            out.write(bytes);
            out.flush();
        }
    }
}
