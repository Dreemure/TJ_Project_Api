package com.tjxt.tjauth.Security;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 本项目的 DaoAuthenticationProvider。
 *
 * <p>密码哈希目前由 user 服务持有并校验，gRPC 不回传哈希，因此远程已校验的
 * {@link LoginUserDetails} 没有本地密文可匹配；只有在本地存在哈希时才走标准
 * {@link PasswordEncoder} 校验（历史/测试场景）。</p>
 */
public class TjDaoAuthenticationProvider extends DaoAuthenticationProvider {

    public TjDaoAuthenticationProvider(UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        super(userDetailsService);
        setPasswordEncoder(passwordEncoder);
        // 账号不存在与密码错误对调用方不可区分，避免账号枚举
        setHideUserNotFoundExceptions(true);
    }

    @Override
    protected void additionalAuthenticationChecks(UserDetails userDetails,
                                                  UsernamePasswordAuthenticationToken authentication)
            throws AuthenticationException {
        if (userDetails instanceof LoginUserDetails details
                && details.isRemoteVerified() && !details.hasPasswordHash()) {
            // 密码已由 user 服务校验，本地无密文可匹配
            return;
        }
        super.additionalAuthenticationChecks(userDetails, authentication);
    }
}
