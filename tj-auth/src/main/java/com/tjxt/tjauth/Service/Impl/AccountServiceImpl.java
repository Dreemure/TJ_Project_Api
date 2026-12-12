package com.tjxt.tjauth.Service.Impl;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Config.WxMiniappProperties;
import com.tjxt.tjauth.Constants.AuthConstants;
import com.tjxt.tjauth.Model.Dto.WxLoginFormDTO;
import com.tjxt.tjauth.Mapper.PrivilegeMapper;
import com.tjxt.tjauth.Model.Entity.AdminSession;
import com.tjxt.tjauth.Security.LoginCredentialContext;
import com.tjxt.tjauth.Security.LoginUserDetails;
import com.tjxt.tjauth.Service.WebSessionService;
import com.tjxt.tjauth.Service.IAccountService;
import com.tjxt.tjauth.Service.ILoginRecordService;
import com.tjxt.tjauth.Service.LoginAttemptGuard;
import com.tjxt.tjauth.Utils.JwtIssuer;
import com.tjxt.tjauth.Utils.RefreshCookieWriter;
import com.tjxt.tjauth.Utils.WxMiniappClient;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.UnauthorizedException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjcommon.Security.SecurityAudit;
import com.tjxt.tjcommon.Utils.WebUtils;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * 账号服务实现。
 * 职责：处理登录、登出、刷新 token 三大核心流程。
 * 说明：
 *   - 登录：交给 Spring Security 的 AuthenticationManager 校验账号（内部 gRPC 调 user 服务），
 *     通过后签发 access/refresh token → 记录登录日志
 *   - 登出：清理 refresh token 的 Redis JTI → 清除 Cookie
 *   - 刷新：校验 refresh token → 签发新的双 token
 *   - 小程序登录：微信 code2session 换手机号 → gRPC 按手机号定位账号 → 走同一套签发逻辑
 *
 * @author Dream
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountServiceImpl implements IAccountService {

    /**
     * 学生角色 id。
     * <p>与 {@code UserConstants.STUDENT_ROLE_ID} 一致（= 2）。
     * 小程序端只可能是学生，所以这里直接用常量；不从 user 服务回查，
     * 省一次 gRPC 往返 —— 但这也意味着**若将来角色表调整，两处要同步改**。
     */
    private static final Long STUDENT_ROLE_ID = 2L;

    /** 小程序登录方式（与 {@link WxLoginFormDTO#getType()} 对应） */
    private static final int WX_LOGIN_TYPE_MINIPROGRAM = 3;
    private static final int WX_LOGIN_TYPE_PHONE = 4;

    private final JwtIssuer jwtIssuer;
    private final UserGrpcClient userGrpcClient;
    private final AuthenticationManager authenticationManager;
    private final ILoginRecordService loginRecordService;
    private final AuthProperties authProperties;
    private final RefreshCookieWriter refreshCookieWriter;
    private final WebSessionService webSessionService;
    private final WxMiniappClient wxMiniappClient;
    private final WxMiniappProperties wxMiniappProperties;
    private final LoginAttemptGuard loginAttemptGuard;
    private final PrivilegeMapper privilegeMapper;

    // ==================== 登录 ====================

    @Override
    public String login(LoginFormDTO loginDTO, boolean isStaff, String dpopJkt) {
        long authenticatedAt = System.currentTimeMillis();
        // 0. 失败锁定：同账号窗口内失败次数过多时直接 429（沿用手机号作为限流键）
        String account = loginDTO.getCellPhone();
        loginAttemptGuard.check(account);

        // 1. 交给 Spring Security 完成凭据校验；user 服务的失败在 provider 内统一收敛为 AuthenticationException
        LoginUserDTO detail;
        try {
            detail = authenticate(loginDTO, isStaff, account);
        } catch (AuthenticationException e) {
            loginAttemptGuard.recordFailure(account);
            // 账号不存在 / 密码错误 / 账号禁用不给外部区分，统一提示，避免账号枚举
            throw new BadRequestException("登录信息有误");
        } catch (RuntimeException e) {
            loginAttemptGuard.recordFailure(account);
            throw e;
        }
        loginAttemptGuard.clear(account);

        // 2. 设置"记住我"标记；DPoP 令牌绑定：登录成功后签发的双 token 都带 cnf.jkt
        detail.setRememberMe(loginDTO.getRememberMe());
        detail.setAuthenticatedAt(authenticatedAt);
        detail.setDpopJkt(dpopJkt);

        String loginScope = isStaff ? AuthConstants.LOGIN_SCOPE_ADMIN : AuthConstants.LOGIN_SCOPE_USER;
        String accessToken = establishSession(detail, loginScope);

        // 5. 记录登录日志（成功审计由 AuthenticationEventListener 从认证事件输出，避免重复）
        loginRecordService.loginSuccess(loginDTO.getCellPhone(), detail.getUserId());

        // 6. 返回 access token
        return accessToken;
    }

    /**
     * 调用 AuthenticationManager 校验账号，返回 user 服务给出的登录用户。
     *
     * @param loginDTO 登录表单
     * @param isStaff  是否管理端登录
     * @param account  限流键（手机号）
     * @return 认证通过后的登录用户
     * @throws AuthenticationException 凭据校验失败
     */
    private LoginUserDTO authenticate(LoginFormDTO loginDTO, boolean isStaff, String account)
            throws AuthenticationException {
        // 用户名登录（历史接口）没有手机号，用用户名作为认证主体
        String principal = StringUtils.hasText(account) ? account : loginDTO.getUsername();
        if (!StringUtils.hasText(principal)) {
            throw new BadCredentialsException("账号或密码不正确");
        }
        Authentication authentication;
        // UserDetailsService 需要完整表单（user 服务校验密码），上下文只在本次同步调用内有效
        try (LoginCredentialContext.Scope ignored = LoginCredentialContext.bind(loginDTO, isStaff)) {
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(principal, loginDTO.getPassword()));
        }
        return ((LoginUserDetails) authentication.getPrincipal()).getLoginUser();
    }

    // ==================== 小程序登录 ====================

    @Override
    public String wxLogin(WxLoginFormDTO form) {
        Integer type = form.getType();
        if (type == null) {
            throw new BadRequestException("缺少登录方式");
        }

        if (type == WX_LOGIN_TYPE_PHONE) {
            return loginByWxPhone(form);
        }
        if (type == WX_LOGIN_TYPE_MINIPROGRAM) {
            return loginByWxCode(form);
        }
        throw new BadRequestException("小程序登录方式不支持：" + type);
    }

    /** 用微信 code 换取 openid/unionid 后绑定到当前账号。 */
    @Override
    public void bindWxOpenid(WxLoginFormDTO form, Long userId) {
        if (userId == null || form == null || !StringUtils.hasText(form.getCode())) {
            throw new BadRequestException("缺少微信绑定 code");
        }
        var session = wxMiniappClient.exchangeCode(form.getCode());
        userGrpcClient.bindWxOpenid(userId, session.getOpenid(), session.getUnionid());
    }

    /**
     * 手机号一键登录。
     *
     * <p>流程：{@code phoneCode} 换手机号 → 按手机号定位账号 → 签发 token。
     * 这条链路是**可用**的（不依赖 openid 落库），因为账号体系本来就是以手机号为唯一标识。
     */
    private String loginByWxPhone(WxLoginFormDTO form) {
        long authenticatedAt = System.currentTimeMillis();
        // 1. 用微信的 phoneCode 换手机号；服务端负责获取并缓存 access_token。
        String cellPhone = wxMiniappClient.exchangePhone(form.getPhoneCode());

        // 2. 按手机号定位账号（注意：exchangeUserIdWithPhone 只查不建，未注册会返回 null）
        Long userId = userGrpcClient.exchangeUserIdWithPhone(cellPhone);
        if (userId == null) {
            // 这里刻意**不**自动建号：注册要带手机号验证码、昵称、初始密码策略等，
            // 隐式建号会绕过这些校验。产品上如果需要"首次登录即注册"，
            // 应单独调 user 服务的注册接口，而不是在登录流程里顺手建。
            throw new BadRequestException("该手机号尚未注册，请先在 App/官网注册后使用");
        }

        // 3. 组装登录用户信息并签发 token
        LoginUserDTO user = new LoginUserDTO();
        user.setUserId(userId);
        user.setRoleId(STUDENT_ROLE_ID);
        user.setRememberMe(Boolean.TRUE.equals(form.getRememberMe()));

        user.setAuthenticatedAt(authenticatedAt);
        String accessToken = establishSession(user, AuthConstants.LOGIN_SCOPE_USER);
        loginRecordService.loginSuccess(cellPhone, userId);
        return accessToken;
    }

    /**
     * 按微信 code 登录。openid 必须已经绑定到本站学生账号。
     */
    private String loginByWxCode(WxLoginFormDTO form) {
        long authenticatedAt = System.currentTimeMillis();
        // 1. 先用 code 换到 openid —— 这一步是有意义的：它能立刻暴露
        //    "凭据没配 / code 过期或重复使用" 这类问题，错误信息比笼统的
        //    "不支持" 有用得多（错误码翻译见 WxMiniappClient#describeError）。
        var session = wxMiniappClient.exchangeCode(form.getCode());

        Long userId = userGrpcClient.exchangeUserIdWithWxOpenid(session.getOpenid());
        if (userId == null) {
            throw new BadRequestException("该微信账号尚未绑定天机学堂账号，请先使用手机号登录完成绑定");
        }
        LoginUserDTO user = new LoginUserDTO();
        user.setUserId(userId);
        user.setRoleId(STUDENT_ROLE_ID);
        user.setRememberMe(Boolean.TRUE.equals(form.getRememberMe()));
        user.setAuthenticatedAt(authenticatedAt);
        String accessToken = establishSession(user, AuthConstants.LOGIN_SCOPE_USER);
        loginRecordService.loginSuccess(null, userId);
        return accessToken;
    }

    /** 只保留前 8 位，用于日志里确认链路通不通，又不完整暴露用户标识 */
    private String abbreviate(String openid) {
        if (openid == null) {
            return "(null)";
        }
        return openid.length() <= 8 ? openid : openid.substring(0, 8) + "…";
    }

    // ==================== 登出 ====================

    @Override
    public void logout(String scope, LoginUserDTO principal) {
        if (principal != null && scope.equals(principal.getLoginScope())) {
            webSessionService.revoke(principal.getUserId(), principal.getSessionId());
        }
        String cookieName = refreshCookie(scope);
        revokeRefreshCookie(scope, cookieName);
        refreshCookieWriter.write(cookieName, "", 0);
    }

    // ==================== 刷新 token ====================

    @Override
    public String refreshToken(String refreshToken, boolean adminSessionRequired, String dpopJkt) {
        var ticket = jwtIssuer.readRefreshTicket(refreshToken);
        if (ticket == null) {
            SecurityAudit.refreshRejected("invalid_or_expired", null);
            throw new BadRequestException("refresh token 无效或已过期");
        }
        LoginUserDTO user = ticket.user();
        String expectedScope = adminSessionRequired
                ? AuthConstants.LOGIN_SCOPE_ADMIN : AuthConstants.LOGIN_SCOPE_USER;
        if (!expectedScope.equals(user.getLoginScope())) {
            throw new BadRequestException("refresh token 与登录端不匹配");
        }
        // DPoP 令牌绑定：refresh token 若绑定过客户端，本次 proof 的 jkt 必须与之一致，
        // 缺失或不同都视为“令牌不属于这个客户端”，在 consume/轮换之前直接拒绝。
        // 未绑定的 refresh token（小程序登录 / 本地关闭 DPoP）保持无绑定，继续轮换。
        String boundJkt = jwtIssuer.readRefreshJkt(ticket.id());
        if (boundJkt != null) {
            if (!boundJkt.equals(dpopJkt)) {
                SecurityAudit.refreshRejected("jkt_mismatch", user.getUserId());
                throw new UnauthorizedException("令牌未绑定该客户端");
            }
            user.setDpopJkt(boundJkt);
        }
        if (!jwtIssuer.isAccountSessionCurrent(user) || !webSessionService.isActive(user.getSessionId())) {
            jwtIssuer.consumeRefreshTicket(ticket);
            throw new BadRequestException("会话已失效，请重新登录");
        }

        if (!jwtIssuer.consumeRefreshTicket(ticket)) {
            SecurityAudit.refreshRejected("reused_or_revoked", user.getUserId());
            // 30 秒内仍能看到"已消费"标记：可能是宽限期内的重复请求，也可能是重放
            if (jwtIssuer.wasConsumedRecently(ticket)) {
                var cached = jwtIssuer.readRefreshResult(ticket.id());
                if (cached != null) {
                    // 双标签页/网络重试：原样返回上次签发的令牌，不撤销会话
                    SecurityAudit.refreshReplayGrace(user.getUserId());
                    refreshCookieWriter.write(refreshCookie(expectedScope), cached.refreshToken(), cached.maxAge());
                    return cached.accessToken();
                }
                // 没有缓存可复用，按泄露处理
                SecurityAudit.refreshReused(user.getUserId());
                webSessionService.revoke(user.getUserId(), user.getSessionId());
                throw new UnauthorizedException("检测到 refresh token 重放，当前会话已失效，请重新登录");
            }
            throw new BadRequestException("refresh token 已被使用或已失效");
        }
        var session = webSessionService.touch(user.getSessionId());
        if (session == null) {
            throw new BadRequestException("会话已失效，请重新登录");
        }

        var pair = issueTokenPair(user, expectedScope, session);
        jwtIssuer.cacheRefreshResult(ticket.id(), pair.accessToken(), pair.refreshToken(), pair.maxAge());
        return pair.accessToken();
    }

    // ==================== 私有方法 ====================

    /**
     * 生成 access token + refresh token，并把 refresh token 写入 Cookie。
     *
     * @param user 登录用户信息
     * @return access token（返回给前端，用于后续请求的 Authorization 头）
     */
    private String establishSession(LoginUserDTO user, String scope) {
        if (!jwtIssuer.isAccountSessionCurrent(user)) {
            throw new BadRequestException("账号状态已变更，请重新登录");
        }
        var session = webSessionService.create(user, AuthConstants.LOGIN_SCOPE_ADMIN.equals(scope));
        return generateToken(user, scope, session);
    }

    /** 生成 access/refresh token 并写刷新 Cookie；rememberMe 时 Cookie 过期跟随会话。 */
    private String generateToken(LoginUserDTO user, String loginScope, AdminSession session) {
        return issueTokenPair(user, loginScope, session).accessToken();
    }

    /** 签发令牌对并写刷新 Cookie；宽限期重放需要拿到两枚 token 与 Max-Age。 */
    private TokenPair issueTokenPair(LoginUserDTO user, String loginScope, AdminSession session) {
        // 权限码：登录时按角色加载一次，写入令牌声明（后续改权限需重新登录）
        if (user.getPermissions() == null && user.getRoleId() != null) {
            user.setPermissions(privilegeMapper.selectCodesByRoleId(user.getRoleId()));
        }
        // DPoP：user.dpopJkt 为 null 时不写 cnf（小程序 / 关闭 DPoP 的场景）
        String jkt = user.getDpopJkt();
        String accessToken = jwtIssuer.issueToken(user, loginScope, session.getId(), jkt);
        String refreshToken = jwtIssuer.issueRefreshToken(user, loginScope, session.getId(), jkt);
        long remainingSeconds = Math.max(1, (session.getExpiresAt() - System.currentTimeMillis()) / 1000);
        int maxAge = Boolean.TRUE.equals(user.getRememberMe())
                ? (int) Math.min(remainingSeconds, authProperties.getJwt().getRememberMeTtl().toSeconds())
                : -1;
        refreshCookieWriter.write(refreshCookie(loginScope), refreshToken, maxAge);
        return new TokenPair(accessToken, refreshToken, maxAge);
    }

    /** 一次续期签发的两枚令牌及其 Cookie 过期时间。 */
    private record TokenPair(String accessToken, String refreshToken, int maxAge) {
    }

    /** 按登录端返回刷新 Cookie 名（refresh / admin-refresh）。 */
    private String refreshCookie(String scope) {
        return AuthConstants.LOGIN_SCOPE_ADMIN.equals(scope)
                ? AuthConstants.ADMIN_REFRESH_HEADER : AuthConstants.REFRESH_HEADER;
    }

    /** 根据签名确认刷新 Cookie 所属会话，再撤销会话和 JTI。 */
    private void revokeRefreshCookie(String scope, String cookieName) {
        String refreshToken = WebUtils.getCookie(cookieName);
        if (!StringUtils.hasText(refreshToken)) {
            return;
        }
        String decodedToken;
        try {
            decodedToken = URLDecoder.decode(refreshToken, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.debug("refresh token Cookie 解码失败，跳过服务端会话撤销");
            return;
        }
        var ticket = jwtIssuer.readRefreshTicket(decodedToken);
        if (ticket != null && scope.equals(ticket.user().getLoginScope())) {
            webSessionService.revoke(ticket.user().getUserId(), ticket.user().getSessionId());
            jwtIssuer.consumeRefreshTicket(ticket);
        }
    }
}
