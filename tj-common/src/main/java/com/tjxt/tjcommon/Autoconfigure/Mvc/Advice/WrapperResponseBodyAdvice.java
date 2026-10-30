package com.tjxt.tjcommon.Autoconfigure.Mvc.Advice;

import com.tjxt.tjcommon.Constants.Constant;
import com.tjxt.tjcommon.Model.Response.R;
import com.tjxt.tjcommon.Utils.WebUtils;
import io.reactivex.rxjava3.annotations.NonNull;
import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;


/**
 * 响应体统一包装增强器（仅网关请求生效）。
 * <p>
 * 职责：将 Controller 返回的非 {@code R} 类型响应体，自动包装为 {@code R<T>} 统一格式，并注入链路追踪 ID。
 * <p>
 * 行为：若返回类型已是 {@code R} 或 {@code /v2/api-docs} 路径，则直接放行；否则包装为 {@code R.ok(body)} 并设置 requestId。
 * <p>
 * 使用：通过 {@link RestControllerAdvice} 全局生效，仅在 {@code WebUtils.isGatewayRequest()} 为 true 时触发。
 * <p>
 * 说明：{@code @RestControllerAdvice} 是 Spring MVC 提供的全局增强注解，是 {@code @ControllerAdvice}
 * 与 {@code @ResponseBody} 的组合，核心作用是提供统一异常处理（配合 {@code @ExceptionHandler}）、
 * 统一数据格式（配合 {@code ResponseBodyAdvice}，如本类）以及数据绑定预处理（配合
 * {@code @InitBinder} / {@code @ModelAttribute}）。生效范围默认是所有标注 {@code @RestController}
 * 的类，也可通过 {@code basePackages}、{@code assignableTypes} 等属性限定。
 */
@RestControllerAdvice
public class WrapperResponseBodyAdvice implements ResponseBodyAdvice<Object> {
    @Override
    public boolean supports(MethodParameter returnType, @NonNull @org.jspecify.annotations.NonNull Class<? extends HttpMessageConverter<?>> converterType) {
        return returnType.getParameterType() != R.class && WebUtils.isGatewayRequest();
    }

    @Override
    public Object beforeBodyWrite(
            Object body, @NonNull @org.jspecify.annotations.NonNull MethodParameter returnType, @NonNull @org.jspecify.annotations.NonNull MediaType selectedContentType,
            @NonNull @org.jspecify.annotations.NonNull Class<? extends HttpMessageConverter<?>> selectedConverterType,
            @NonNull ServerHttpRequest request, @NonNull @org.jspecify.annotations.NonNull ServerHttpResponse response) {
        if (request.getURI().getPath().equals("/v2/api-docs")) return body;
        if (body == null) return R.ok().requestId(MDC.get(Constant.REQUEST_ID_HEADER));
        if(body instanceof R) return body;
        return R.ok(body).requestId(MDC.get(Constant.REQUEST_ID_HEADER));
    }
}
