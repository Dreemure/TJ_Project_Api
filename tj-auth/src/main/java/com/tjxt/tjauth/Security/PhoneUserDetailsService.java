package com.tjxt.tjauth.Security;

import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * 按登录标识（手机号/用户名）从 user 服务加载登录用户。
 *
 * <p>user 服务的登录接口同时完成密码/验证码校验，失败、账号不存在、已冻结都返回空；
 * 因此这里统一抛 {@link UsernameNotFoundException}，由 {@code DaoAuthenticationProvider}
 * 的 hideUserNotFoundExceptions 收敛成 BadCredentials，对外不区分具体原因。</p>
 *
 * <p>gRPC 不回传密码哈希，返回的 {@link LoginUserDetails} 标记为远程已校验，
 * 本地不再用 {@code PasswordEncoder} 重复匹配。</p>
 */
@Service
@RequiredArgsConstructor
public class PhoneUserDetailsService implements UserDetailsService {

    private final UserGrpcClient userGrpcClient;

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        LoginCredentialContext.Credentials credentials = LoginCredentialContext.current();
        LoginUserDTO loginUser = userGrpcClient.queryUserDetail(credentials.form(), credentials.staff());
        if (loginUser == null) {
            throw new UsernameNotFoundException("账号或密码不正确");
        }
        return LoginUserDetails.remoteVerified(username, loginUser);
    }
}
