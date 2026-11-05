package com.tjxt.tjmicroservice.Interceptor;

import com.alibaba.fastjson2.JSON;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Context.UserContext;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.grpc.server.GlobalServerInterceptor;

/**
 * 从 gRPC Metadata 恢复两套用户上下文，并在调用结束时清理。
 * <p>Metadata 使用明文 JSON，与 HTTP 的 Base64 用户头不同。
 */
@Slf4j
@GlobalServerInterceptor
public class UserRelayServerInterceptor implements ServerInterceptor {

    private static final Metadata.Key<String> USER_INFO_KEY =
            Metadata.Key.of("user-info", Metadata.ASCII_STRING_MARSHALLER);

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call,
            Metadata headers,
            ServerCallHandler<ReqT, RespT> next) {

        // 只解析一次，回调里复用
        LoginUserDTO user = parseUser(headers);

        ServerCall.Listener<ReqT> delegate = next.startCall(call, headers);

        return new ForwardingServerCallListener.SimpleForwardingServerCallListener<>(delegate) {
            @Override
            public void onMessage(ReqT message) {
                withUser(user, () -> super.onMessage(message));
            }

            @Override
            public void onHalfClose() {
                withUser(user, super::onHalfClose);
            }

            @Override
            public void onCancel() {
                try {
                    super.onCancel();
                } finally {
                    clear();   // ✅ 避免线程池污染
                }
            }

            @Override
            public void onComplete() {
                try {
                    super.onComplete();
                } finally {
                    clear();   // ✅ 避免线程池污染
                }
            }
        };
    }

    /** 解析 user-info，失败只告警不影响调用 */
    private static LoginUserDTO parseUser(Metadata headers) {
        String json = headers.get(USER_INFO_KEY);
        if (json == null) {
            return null;
        }
        try {
            return JSON.parseObject(json, LoginUserDTO.class);
        } catch (Exception e) {
            log.warn("解析 gRPC user-info 失败", e);
            return null;
        }
    }

    /** 设置登录用户后执行回调（回调线程可能与 interceptCall 不同，所以每个回调都要设置） */
    private static void withUser(LoginUserDTO user, Runnable action) {
        if (user != null) {
            UserContext.set(user);
            // 同步到 tj-common 的 UserContext（只存 userId）
            // 这是**另一个独立的 ThreadLocal**：业务代码（含 MyBatis 审计字段自动填充）读的是
            // com.tjxt.tjcommon.Utils.UserContext.getUser()。gRPC 服务端方法里拿不到用户，
            // 根因就在这 —— 只写上面那个的话 UserContext.getUser() 恒为 null
            // （例如 LearningService#isLessonValid 会一律判定"无权限"）。
            com.tjxt.tjcommon.Utils.UserContext.setUser(user.getUserId());
        }
        action.run();
    }

    /** 清理两个用户上下文 ThreadLocal，避免线程复用串号 */
    private static void clear() {
        UserContext.clear();
        com.tjxt.tjcommon.Utils.UserContext.removeUser();
    }
}
