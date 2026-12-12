package com.tjxt.tjauth.Security;

import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;

/**
 * 登录凭据上下文。
 *
 * <p>Spring Security 的 {@code DaoAuthenticationProvider} 只把用户名传给 {@code UserDetailsService}，
 * 而本系统的密码由 user 服务校验、gRPC 不回传哈希，校验需要完整的登录表单（手机号/用户名 + 密码/验证码）。
 * 因此在一次同步 {@code authenticate()} 调用期间绑定表单，调用结束立即清理，避免线程复用导致跨请求泄漏。</p>
 */
public final class LoginCredentialContext {

    private static final ThreadLocal<Credentials> CURRENT = new ThreadLocal<>();

    private LoginCredentialContext() {
        // 工具类私有构造，防止实例化
    }

    /**
     * 绑定本次登录的凭据。放在 try-with-resources 中使用。
     *
     * @param form  登录表单
     * @param staff 是否管理端登录
     * @return 作用域句柄，关闭时恢复上一次绑定
     */
    public static Scope bind(LoginFormDTO form, boolean staff) {
        Credentials previous = CURRENT.get();
        CURRENT.set(new Credentials(form, staff));
        return new Scope(previous);
    }

    /**
     * 读取当前绑定的凭据。
     *
     * @return 当前登录凭据
     * @throws IllegalStateException 不在登录认证调用链内时抛出
     */
    public static Credentials current() {
        Credentials credentials = CURRENT.get();
        if (credentials == null) {
            throw new IllegalStateException("登录凭据上下文未绑定，UserDetailsService 只能由登录流程调用");
        }
        return credentials;
    }

    /** 一次登录的凭据快照。 */
    public record Credentials(LoginFormDTO form, boolean staff) {
    }

    /** 作用域句柄：支持嵌套绑定，退出时恢复到上一层。 */
    public static final class Scope implements AutoCloseable {

        private final Credentials previous;

        private Scope(Credentials previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }
}
