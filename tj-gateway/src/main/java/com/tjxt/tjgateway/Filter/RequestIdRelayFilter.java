package com.tjxt.tjgateway.Filter;

import cn.hutool.core.lang.UUID;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import static com.tjxt.tjcommon.Constants.Constant.GATEWAY_ORIGIN_NAME;
import static com.tjxt.tjcommon.Constants.Constant.REQUEST_FROM_HEADER;
import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;
import static com.tjxt.tjcommon.Constants.Constant.TRACE_ID;
import static com.tjxt.tjcommon.Constants.Constant.TRACE_ID_HEADER;

/**
 * 请求ID中继过滤器（网关入口，最先执行）。
 * 职责：
 *   1. 生成 requestId / traceId，写入 MDC（供日志链路追踪）与请求头（供下游服务透传）
 *   2. 标记请求来源为 gateway（下游可用 WebUtils#isGatewayRequest 判断）
 * 说明：网关自己生成 ID 而不是沿用客户端传入值，避免外部伪造链路ID；请求结束后清理 MDC（线程池复用）。
 */
@Slf4j
@Component
public class RequestIdRelayFilter implements WebFilter, Ordered {

    /**
     * 第三方支付回调的路径前缀：这些请求不能被标记为"网关来源"。
     *
     * <p>为什么：{@code WrapperResponseBodyAdvice} 会把网关来源的响应包成 {@code R<T>} JSON，
     * 而支付回调必须原样返回渠道要求的格式（微信 V2 是 XML、支付宝是纯文本 {@code success}）——
     * 被包成 JSON 后渠道会判定"通知失败"并无限重推。</p>
     *
     * <p>⚠️ 老项目的前缀是 {@code /ps/notify}，本项目 pay-service 的网关路由是
     * {@code Path=/pay/**} + {@code StripPrefix=1}，所以回调在网关侧是
     * {@code /pay/notify/**} 与 {@code /pay/v2/notify/**}（NotifyController 两个都挂了）。
     * 不要把旧前缀改回来。当前默认让渠道直连 pay-service（{@code tj.pay.notify-host}），
     * 这条判断只在"回调改走网关"时才生效，但必须是对的。</p>
     */
    private static final String NOTIFY_PATH_PREFIX = "/pay/notify";

    /** 与 {@link #NOTIFY_PATH_PREFIX} 并列的第二段回调路径 */
    private static final String NOTIFY_PATH_PREFIX_V2 = "/pay/v2/notify";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        // 1. 生成 requestId 并写入日志变量池；traceId 取同一个值，供 %X{traceId} 与下游接续
        String requestId = UUID.randomUUID().toString(true);
        MDC.put(REQUEST_ID_HEADER, requestId);
        MDC.put(TRACE_ID, requestId);

        // 2. 更新请求头：requestId + traceId + 来源标识
        String path = exchange.getRequest().getPath().value();
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.set(REQUEST_ID_HEADER, requestId);
                    headers.set(TRACE_ID_HEADER, requestId); // 下游 TraceContextFilter 直接沿用，不再另生成
                    if (!path.startsWith(NOTIFY_PATH_PREFIX) && !path.startsWith(NOTIFY_PATH_PREFIX_V2)) { // 回调接口不标记"网关来源"
                        headers.set(REQUEST_FROM_HEADER, GATEWAY_ORIGIN_NAME); // 标记要转到哪个服务
                    }
                })
                .build();

        return chain.filter(exchange.mutate().request(request).build())
                .doFinally(signal -> { // 返回后移除MDC日志清空线程
                    MDC.remove(REQUEST_ID_HEADER);
                    MDC.remove(TRACE_ID);
                });
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
