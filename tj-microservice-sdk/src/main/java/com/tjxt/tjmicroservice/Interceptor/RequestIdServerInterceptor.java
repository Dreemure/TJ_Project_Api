package com.tjxt.tjmicroservice.Interceptor;

import com.tjxt.tjcommon.Utils.RequestIdUtil;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.grpc.server.GlobalServerInterceptor;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;

/**
 * 将 gRPC Metadata 中的 requestId 写入 MDC，并在调用完成后清理。
 * <p>监听回调可能切换线程，须在回调边界恢复上下文。
 */
@Slf4j
@GlobalServerInterceptor
public class RequestIdServerInterceptor implements ServerInterceptor {

    private static final Metadata.Key<String> REQUEST_ID_KEY =
            Metadata.Key.of(REQUEST_ID_HEADER, Metadata.ASCII_STRING_MARSHALLER);

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call,
            Metadata headers,
            ServerCallHandler<ReqT, RespT> next) {

        // 上游没带（例如非 Java 客户端、老版本服务）就生成一个，保证服务端日志一定有链路ID
        String incoming = headers.get(REQUEST_ID_KEY);
        final String requestId = (incoming == null || incoming.isBlank())
                ? RequestIdUtil.generate()
                : incoming;

        ServerCall.Listener<ReqT> delegate = next.startCall(call, headers);

        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<>(delegate) {
            @Override
            public void onReady() {
                withRequestId(requestId, super::onReady);
            }

            @Override
            public void onMessage(ReqT message) {
                withRequestId(requestId, () -> super.onMessage(message));
            }

            @Override
            public void onHalfClose() {
                withRequestId(requestId, super::onHalfClose);
            }

            @Override
            public void onCancel() {
                try {
                    super.onCancel();
                } finally {
                    RequestIdUtil.clear();
                }
            }

            @Override
            public void onComplete() {
                try {
                    super.onComplete();
                } finally {
                    RequestIdUtil.clear();
                }
            }
        };
    }

    /** 设置链路ID后执行回调（回调线程可能与 interceptCall 不同，所以每个回调都要设置） */
    private static void withRequestId(String requestId, Runnable action) {
        RequestIdUtil.mark(requestId);
        action.run();
    }
}
