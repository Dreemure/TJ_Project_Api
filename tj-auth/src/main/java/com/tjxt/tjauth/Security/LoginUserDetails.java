package com.tjxt.tjauth.Security;

import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjcommon.Utils.RoleUtils;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/**
 * 登录用户的 {@link UserDetails} 封装。
 *
 * <p>两种来源：{@link #remoteVerified} 表示密码已由 user 服务校验（gRPC 不回传哈希，本地无哈希可匹配）；
 * {@link #withPasswordHash} 供本地持有哈希的场景使用，仍走标准 {@code PasswordEncoder} 匹配。</p>
 */
public final class LoginUserDetails implements UserDetails {

    private final String username;
    private final LoginUserDTO loginUser;
    private final String passwordHash;
    private final boolean remoteVerified;

    private LoginUserDetails(String username, LoginUserDTO loginUser, String passwordHash, boolean remoteVerified) {
        this.username = username;
        this.loginUser = loginUser;
        this.passwordHash = passwordHash;
        this.remoteVerified = remoteVerified;
    }

    /**
     * 密码已由 user 服务校验通过的登录用户。
     *
     * @param username  登录标识（手机号/用户名）
     * @param loginUser 用户服务返回的登录用户
     * @return 用户详情
     */
    public static LoginUserDetails remoteVerified(String username, LoginUserDTO loginUser) {
        return new LoginUserDetails(username, loginUser, null, true);
    }

    /**
     * 携带本地密码哈希的登录用户，交由 {@code PasswordEncoder} 校验。
     *
     * @param username     登录标识
     * @param loginUser    登录用户
     * @param passwordHash 数据库中的密码哈希（可带 {@code {bcrypt}} 前缀）
     * @return 用户详情
     */
    public static LoginUserDetails withPasswordHash(String username, LoginUserDTO loginUser, String passwordHash) {
        return new LoginUserDetails(username, loginUser, passwordHash, false);
    }

    /** 登录用户信息，登录成功后的 token 签发依赖它。 */
    public LoginUserDTO getLoginUser() {
        return loginUser;
    }

    /**
     * 是否由 user 服务完成密码校验。
     *
     * @return 已远程校验时为 {@code true}
     */
    public boolean isRemoteVerified() {
        return remoteVerified;
    }

    /**
     * 本地是否存在可匹配的密码哈希。
     *
     * @return 存在非空哈希时为 {@code true}
     */
    public boolean hasPasswordHash() {
        return passwordHash != null && !passwordHash.isEmpty();
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        List<GrantedAuthority> authorities = RoleUtils.resolve(loginUser).stream()
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority(role))
                .toList();
        return authorities;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return username;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        // 冻结/禁用由 user 服务在 queryUserDetail 内判定并返回失败，这里不会拿到已禁用账号
        return true;
    }
}
