package com.tjxt.tjcommon.Autoconfigure.Mvc;

import com.alibaba.fastjson2.JSONWriter;
import com.alibaba.fastjson2.support.config.FastJsonConfig;
import com.alibaba.fastjson2.support.spring6.http.converter.FastJsonHttpMessageConverter;
import com.tjxt.tjcommon.Utils.DateUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.TimeZone;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Fastjson2 序列化配置。
 * 替代默认的 Jackson，统一日期格式（{@code yyyy-MM-dd HH:mm:ss}）与时区（东八区）。
 * <p>说明：本类是 Fastjson2 消息转换器的**唯一注册点**（MvcConfig 不再重复注册同名 Bean，
 * 否则 Spring Boot 会因 bean 定义覆盖（BeanDefinitionOverrideException）导致服务启动失败）；
 * 返回类型写成具体的 {@link FastJsonHttpMessageConverter}，便于其他配置按类型注入。
 *
 * <p><b>本次变更：去掉 {@code JSONWriter.Feature.WriteLongAsString}，只保留 {@code BrowserCompatible}。</b>
 *
 * <p><b>为什么改</b>：{@code WriteLongAsString} 是**全局**特性，按官方文档"将 Long 序列化为 String"
 * —— 响应体里<b>所有</b> Long 都变成字符串（课程/小节/问题 id、userId、{@code PageDTO.total}……），
 * 前端每个 id 比较都得写 {@code String(a) === String(b)}，TypeScript 里声明的 {@code id: number}
 * 与运行时类型长期对不上。前端「消息中心」等页面要求 id 以数字返回，故移除。
 *
 * <p><b>移除后的实际效果（已用 2.0.65 实测，不是推测）</b>：
 * <ul>
 *   <li>小数值 Long（如 {@code 123}）→ JSON 数字 {@code "small":123}；</li>
 *   <li>超过 JS 安全整数范围的 Long → <b>仍然是字符串</b>！因为保留的 {@code BrowserCompatible}
 *       按官方文档就是"在大范围超过 JavaScript 支持的整数，输出为字符串格式"；实测：
 *       {@code small=123} 输出数字，{@code 1561895814668771330} 输出 {@code "1561895814668771330"}。</li>
 * </ul>
 * 也就是说：<b>本项目雪花算法生成的 id（约 1.9e18 &gt; 2^53-1）在当前配置下依旧是 JSON 字符串</b>，
 * 只有 {@code type}/{@code pages}/{@code total} 这类小整数变成了数字。前端若要求"所有 id 都能直接用
 * {@code ===} 比较"，还需要再去掉 {@code BrowserCompatible}（见下方"取舍"）。
 *
 * <p><b>取舍（前端必需知道）</b>：JS 的 Number 是 IEEE-754 双精度，安全整数上限 2^53-1 =
 * 9007199254740991（约 9.0e15）。本项目的雪花 id 约 1.9e18 已超出该范围：
 * <ul>
 *   <li><b>保留 {@code BrowserCompatible}（当前状态）</b>：超出范围的 id 序列化成字符串，前端
 *       {@code JSON.parse} 后拿到的是原样字符串 —— 精度绝对安全，但类型是 string，需要按字符串比较/透传；</li>
 *   <li><b>连 {@code BrowserCompatible} 一起去掉</b>：id 变成 JSON 数字，前端可直接 {@code ===} 比较，
 *       但 1.9e18 量级的数字在 JS 里精度只有 256（同一毫秒生成的相邻 id 会被舍入成同一个值），
 *       存在"两个不同 id 在前端相等"的隐患，且在页面里回传该 id 时可能查到别的记录。</li>
 * </ul>
 * 当前选择是"以精度安全为先"：小整数已经是数字，大 id 保持字符串。
 * 若产品确认接受精度风险、必须全数字，只需把下面 {@code setWriterFeatures(...)} 改成
 * {@code config.setWriterFeatures();}（传空/不传），一行即可切换，无需改动任何 DTO。
 *
 * <p><b>关于 {@code @JSONField}</b>：本类设置的是全局默认，注解是字段级覆盖，两者互不影响；
 * 个别字段若反向需要字符串，可在该字段上标注
 * {@code @JSONField(serializeFeatures = JSONWriter.Feature.WriteLongAsString)}。
 * 已确认：仓库内没有任何位置依赖"Long 一定是字符串"（既没有拿它当 Map key 的场景，
 * 也没有字符串拼接后再 {@code parseLong} 的代码）；MQ 层（{@code Fastjson2MessageConverter}）
 * 本来就是 fastjson2 默认行为（Long 为 number），未受本次变更影响。
 */
@Configuration
@ConditionalOnClass(FastJsonHttpMessageConverter.class)
public class Fastjson2Config {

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
        var converter = new FastJsonHttpMessageConverter();
        converter.setFastJsonConfig(config);
        converter.setDefaultCharset(UTF_8);
        return converter;
    }

}
