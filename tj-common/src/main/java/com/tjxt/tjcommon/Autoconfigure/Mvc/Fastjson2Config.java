package com.tjxt.tjcommon.Autoconfigure.Mvc;

import com.alibaba.fastjson2.JSONWriter;
import com.alibaba.fastjson2.support.config.FastJsonConfig;
import com.alibaba.fastjson2.support.spring6.http.converter.FastJsonHttpMessageConverter;
import com.tjxt.tjcommon.Autoconfigure.Mvc.Converter.TjFastJsonHttpMessageConverter;
import com.tjxt.tjcommon.Utils.DateUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.TimeZone;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * HTTP Fastjson2 转换器的唯一注册点，统一日期格式和东八区。
 * <p>BrowserCompatible 将超出 JS 安全整数范围的 Long 输出为字符串；小整数仍是数字。
 */
@Configuration
@ConditionalOnClass(FastJsonHttpMessageConverter.class)
public class Fastjson2Config {

    /**
     * 向 Spring 容器提供fastJSONHTTP消息转换器。
     *
     * @return fastJSONHTTP消息转换器
     */
    @Bean
    @ConditionalOnMissingBean(FastJsonHttpMessageConverter.class)
    public FastJsonHttpMessageConverter fastJsonHttpMessageConverter() {
        // 设置 JVM 默认时区为东八区（Fastjson2 会使用该时区）
        TimeZone.setDefault(TimeZone.getTimeZone(DateUtils.TIME_ZONE_8));

        var config = new FastJsonConfig();
        // 日期格式 & 时区
        config.setDateFormat(DateUtils.DEFAULT_DATE_TIME_FORMAT);
        // 序列化特性：只保留 BrowserCompatible（大于 2^53-1 的 Long/BigInteger 输出为字符串，防 JS 精度丢失）。
        // 原 WriteLongAsString 已移除：它会让所有 Long（含小 id、total）变成字符串，前端类型对不上；
        // 注意它并不等于"Long 全是数字" —— 雪花 id 因 BrowserCompatible 仍是字符串，详见类注释的"取舍"。
        config.setWriterFeatures(
                JSONWriter.Feature.BrowserCompatible
        );
        // 字符编码（可选）
        // 子类把 byte[] 响应直接写原始字节：Actuator /actuator/prometheus 的响应体是
        // byte[]，若交给 fastjson 会被序列化成 [35, 32, ...]，Prometheus 抓取无法解析
        // （曾用 outbox-metrics-relay 兼容层绕过，现改为根因修复）。
        var converter = new TjFastJsonHttpMessageConverter();
        converter.setFastJsonConfig(config);
        converter.setDefaultCharset(UTF_8);
        return converter;
    }

}
