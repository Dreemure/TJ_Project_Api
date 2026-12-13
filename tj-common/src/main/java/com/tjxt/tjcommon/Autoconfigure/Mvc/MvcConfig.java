package com.tjxt.tjcommon.Autoconfigure.Mvc;

import com.alibaba.fastjson2.support.spring6.http.converter.FastJsonHttpMessageConverter;
import com.tjxt.tjcommon.Autoconfigure.Mvc.Advice.CommonExceptionAdvice;
import com.tjxt.tjcommon.Autoconfigure.Mvc.Advice.WrapperResponseBodyAdvice;
import com.tjxt.tjcommon.Autoconfigure.Mvc.Converter.WrapperResponseMessageConverter;
import com.tjxt.tjcommon.Filters.RequestIdFilter;
import com.tjxt.tjcommon.Filters.TraceContextFilter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.servlet.Filter;

/**
 * Spring MVC 公共配置
 * 职责：注册全局异常处理器、请求ID/链路追踪过滤器、响应包装转换器（基于Fastjson2）、响应体增强建议。 Fastjson2 作为消息转换器
 */
@ConditionalOnClass({CommonExceptionAdvice.class, Filter.class})
@Configuration
public class MvcConfig implements WebMvcConfigurer {

    /**
     * 全局异常处理器。
     * @return 通用异常advice
     */
    @Bean
    public CommonExceptionAdvice commonExceptionAdvice() {
        return new CommonExceptionAdvice();
    }

    /**
     * 链路追踪过滤器（最先执行，保证后续过滤器和业务代码的日志都带 traceId）。
     * @return 过滤器registrationbean
     */
    @Bean
    public FilterRegistrationBean<TraceContextFilter> traceContextFilter() {
        FilterRegistrationBean<TraceContextFilter> bean = new FilterRegistrationBean<>();
        bean.setFilter(new TraceContextFilter());
        bean.setName("traceContextFilter");
        bean.addUrlPatterns("/*");
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return bean;
    }

    /**
     * 请求ID过滤器（使用 FilterRegistrationBean 控制顺序，避免与 @WebFilter 重复注册）。
     * 注意：请确保 RequestIdFilter 类上不再标注 @WebFilter 和 @Order。
     * @return 过滤器registrationbean
     */
    @Bean
    public FilterRegistrationBean<RequestIdFilter> requestIdFilter() {
        FilterRegistrationBean<RequestIdFilter> bean = new FilterRegistrationBean<>();
        bean.setFilter(new RequestIdFilter());
        bean.setName("requestIdFilter");
        bean.addUrlPatterns("/*");
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);   // 紧跟在 traceContextFilter 之后
        return bean;
    }

    /*
     * 注意：FastJsonHttpMessageConverter 不在这里注册。
     * 它与 Fastjson2Config#fastJsonHttpMessageConverter 同名，两个自动配置同时生效会抛
     * BeanDefinitionOverrideException（Spring Boot 默认禁止 Bean 覆盖）导致服务启动失败；
     * 统一由 Fastjson2Config 注册，这里只按类型注入使用。
     */

    /**
     * 响应包装消息转换器（仅在非网关环境下生效）。
     * @param fastJsonHttpMessageConverter 传入的fastJSONHTTP消息转换器
     * @return 包装对象响应消息转换器
     */
    @Bean
    @ConditionalOnMissingClass("org.springframework.cloud.gateway.filter.GlobalFilter")
    public WrapperResponseMessageConverter wrapperResponseMessageConverter(
            FastJsonHttpMessageConverter fastJsonHttpMessageConverter
    ) {
        return new WrapperResponseMessageConverter(fastJsonHttpMessageConverter);
    }

    /**
     * 响应体统一包装增强器。
     * @return 包装对象响应内容advice
     */
    @Bean
    public WrapperResponseBodyAdvice wrapperResponseBodyAdvice() {
        return new WrapperResponseBodyAdvice();
    }
}
