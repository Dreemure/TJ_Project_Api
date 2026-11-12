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
 * 仅对网关请求包装统一响应并附带 requestId。
 * <p>已有 R、文档接口及流式事件、音频响应直接输出。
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
        // 流式事件和音频直接输出，不能套 JSON 信封。
        if (MediaType.TEXT_EVENT_STREAM.isCompatibleWith(selectedContentType)
                || "audio".equals(selectedContentType.getType())) return body;
        if (request.getURI().getPath().equals("/v2/api-docs")) return body;
        if (body == null) return R.ok().requestId(MDC.get(Constant.REQUEST_ID_HEADER));
        if(body instanceof R) return body;
        return R.ok(body).requestId(MDC.get(Constant.REQUEST_ID_HEADER));
    }
}
