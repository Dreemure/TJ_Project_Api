package com.tjxt.tjauth.Security;

import com.tjxt.tjcommon.Security.SecurityAudit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.authentication.event.AuthenticationSuccessEvent;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * 把 Spring Security 的认证事件接到既有的 SecurityAudit 审计上。
 *
 * <p>失败审计统一从这里输出（成功/失败各一条），登录流程本身不再重复记账；
 * {@code login_locked} 只由 {@code LoginAttemptGuard} 输出，锁定请求在认证前被拒绝，不会进入这里；
 * {@code InternalAuthenticationServiceException}（UserDetailsService 或 gRPC 内部错误被包装后的类型）
 * 在 {@code AuthenticationConfig} 中补充了失败事件映射，同样走这里，不在 service 层重复记账。</p>
 * <p>具体失败原因只写 debug 日志，不进入审计与响应，避免账号枚举。</p>
 */
@Slf4j
@Component
public class AuthenticationEventListener {

    @EventListener
    public void onSuccess(AuthenticationSuccessEvent event) {
        Authentication authentication = event.getAuthentication();
        SecurityAudit.loginSucceeded(accountOf(authentication), userIdOf(authentication));
    }

    @EventListener
    public void onFailure(AbstractAuthenticationFailureEvent event) {
        SecurityAudit.loginFailed(accountOf(event.getAuthentication()));
        if (log.isDebugEnabled()) {
            log.debug("认证失败：{}", event.getException().getClass().getSimpleName());
        }
    }

    /** 失败事件的 principal 是提交的登录标识字符串，成功事件是 LoginUserDetails。 */
    private String accountOf(Authentication authentication) {
        if (authentication == null) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof LoginUserDetails details) {
            return details.getUsername();
        }
        return principal instanceof String account ? account : null;
    }

    private Long userIdOf(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof LoginUserDetails details) {
            return details.getLoginUser().getUserId();
        }
        return null;
    }
}
