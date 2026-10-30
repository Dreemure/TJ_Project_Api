package com.tjxt.tjauth.Service.Impl;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Config.WxMiniappProperties;
import com.tjxt.tjauth.Constants.AuthConstants;
import com.tjxt.tjauth.Model.Dto.WxLoginFormDTO;
import com.tjxt.tjauth.Service.AdminSessionService;
import com.tjxt.tjauth.Service.IAccountService;
import com.tjxt.tjauth.Service.ILoginRecordService;
import com.tjxt.tjauth.Utils.JwtIssuer;
import com.tjxt.tjauth.Utils.WxMiniappClient;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjcommon.Utils.WebUtils;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * 账号服务实现。
 * 职责：处理登录、登出、刷新 token 三大核心流程。
 * 说明：
 *   - 登录：gRPC 调 user 服务校验账号 → 签发 access/refresh token → 记录登录日志
 *   - 登出：清理 refresh token 的 Redis JTI → 清除 Cookie
 *   - 刷新：校验 refresh token → 签发新的双 token
 *   - 小程序登录：微信 code2session 换手机号 → gRPC 按手机号定位账号 → 走同一套签发逻辑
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
    private final ILoginRecordService loginRecordService;
    private final AuthProperties authProperties;
    private final AdminSessionService adminSessionService;
    private final WxMiniappClient wxMiniappClient;
    private final WxMiniappProperties wxMiniappProperties;

    // ==================== 登录 ====================

    @Override
    public String login(LoginFormDTO loginDTO, boolean isStaff) {
        // 1. gRPC 调用 user 服务校验账号
        LoginUserDTO detail = userGrpcClient.queryUserDetail(loginDTO, isStaff);
        if (detail == null) {
            throw new BadRequestException("登录信息有误");
        }

        // 2. 设置"记住我"标记
        detail.setRememberMe(loginDTO.getRememberMe());

        // 3. 管理端建立服务端会话；门户/小程序仍使用无状态 token
        String loginScope = isStaff ? AuthConstants.LOGIN_SCOPE_ADMIN : AuthConstants.LOGIN_SCOPE_USER;
        String sessionId = null;
        if (isStaff) {
            sessionId = adminSessionService.create(detail).getId();
        }

        // 4. 生成 token（access + refresh）
        String accessToken = generateToken(detail, loginScope, sessionId);

        // 5. 记录登录日志
        loginRecordService.loginSuccess(loginDTO.getCellPhone(), detail.getUserId());

        // 6. 返回 access token
        return accessToken;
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

    /**
     * 手机号一键登录。
     *
     * <p>流程：{@code phoneCode} 换手机号 → 按手机号定位账号 → 签发 token。
     * 这条链路是**可用**的（不依赖 openid 落库），因为账号体系本来就是以手机号为唯一标识。
     */
    private String loginByWxPhone(WxLoginFormDTO form) {
        // 1. 用微信的 phoneCode 换手机号
        //    ⚠️ 目前该方法会抛出"尚未接入"的业务异常 —— 见 WxMiniappClient#exchangePhone
        //    的说明：新版接口是 POST + access_token，需要先实现 access_token 的获取与缓存。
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

        String accessToken = generateToken(user, AuthConstants.LOGIN_SCOPE_USER, null);
        loginRecordService.loginSuccess(cellPhone, userId);
        return accessToken;
    }

    /**
     * 微信一键登录（仅 code）。
     *
     * <h3>⚠️ 当前不可用，原因说清楚</h3>
     * <p>{@code code} 只能换到 <b>openid</b>，换不到手机号。而：
     * <ol>
     *   <li>本站用户表 {@code user} <b>没有 openid 字段</b>（只有 username / cell_phone / password），
     *       所以拿到 openid 也**无法定位到账号**；</li>
     *   <li>因此"只点一下微信登录、不授权手机号"这条路要真正可用，必须先做两件事：</li>
     * </ol>
     * <ul>
     *   <li><b>加字段</b>：{@code user} 表加 {@code wx_openid}（唯一索引）；
     *       若是多端打通还要 {@code wx_unionid}。迁移脚本建议放
     *       {@code docker/mysql/init/}（与其它表结构变更同一处）；</li>
     *   <li><b>加查询/绑定</b>：user 服务新增"按 openid 查用户"的 gRPC 方法，
     *       以及"首次登录时把 openid 绑到已注册账号"的流程
     *       （通常做法：先手机号授权登录一次并绑定，之后就能静默登录）。</li>
     * </ul>
     *
     * <p>在补齐这两步之前，本方法**明确报错**而不是返回一个假 token ——
     * 后者会让前端以为登录成功，实际问题被推迟到调业务接口时才暴露。
     */
    private String loginByWxCode(WxLoginFormDTO form) {
        // 1. 先用 code 换到 openid —— 这一步是有意义的：它能立刻暴露
        //    "凭据没配 / code 过期或重复使用" 这类问题，错误信息比笼统的
        //    "不支持" 有用得多（错误码翻译见 WxMiniappClient#describeError）。
        var session = wxMiniappClient.exchangeCode(form.getCode());

        // 2. openid 目前无处可查（user 表没有该字段），所以到此为止必须报错。
        //    这里把 openid 的前 8 位打进日志，便于运维确认"微信侧确实通了、只是没落库"，
        //    也避免把完整 openid 写进日志（它属于用户标识，能少暴露就少暴露）。
        log.warn("微信一键登录暂不可用：已成功换到 openid（前 8 位 {}），"
                        + "但 user 表缺少 wx_openid 字段，无法定位账号。"
                        + "需先加字段并实现按 openid 查询/绑定，详见 docs/miniapp-login.md",
                abbreviate(session.getOpenid()));

        throw new BadRequestException(
                "微信一键登录尚未开通：服务端需要先支持按 openid 绑定账号。"
                        + "当前请使用「手机号一键登录」，或在官网/App 注册后再用微信登录");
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
    public void logout() {
        revokeRefreshCookie(AuthConstants.REFRESH_HEADER);
        revokeRefreshCookie(AuthConstants.ADMIN_REFRESH_HEADER);
        clearRefreshCookies();
    }

    // ==================== 刷新 token ====================

    @Override
    public String refreshToken(String refreshToken, boolean adminSessionRequired) {
        // 1. 先验签但不要消费 JTI，避免错误登录端或已撤销会话误废掉有效 token
        LoginUserDTO user = jwtIssuer.inspectRefreshToken(refreshToken);
        if (user == null) {
            throw new BadRequestException("refresh token 无效或已过期");
        }
        String expectedScope = adminSessionRequired
                ? AuthConstants.LOGIN_SCOPE_ADMIN : AuthConstants.LOGIN_SCOPE_USER;
        if (!expectedScope.equals(user.getLoginScope())) {
            throw new BadRequestException("refresh token 与登录端不匹配");
        }
        if (adminSessionRequired && !adminSessionService.isActive(user.getSessionId())) {
            jwtIssuer.cleanRefreshToken(refreshToken);
            throw new BadRequestException("会话已失效，请重新登录");
        }

        // 2. 管理端采用一次性 refresh token；门户保持原先可重试的刷新语义。
        if (adminSessionRequired) {
            user = jwtIssuer.parseRefreshToken(refreshToken);
            if (user == null) {
                throw new BadRequestException("refresh token 已被使用或已失效");
            }
            var session = adminSessionService.touch(user.getSessionId());
            if (session == null) {
                throw new BadRequestException("会话已失效，请重新登录");
            }
        }

        // 3. 签发新的双 token
        return generateToken(user, expectedScope, user.getSessionId());
    }

    // ==================== 私有方法 ====================

    /**
     * 生成 access token + refresh token，并把 refresh token 写入 Cookie。
     *
     * @param user 登录用户信息
     * @return access token（返回给前端，用于后续请求的 Authorization 头）
     */
    private String generateToken(LoginUserDTO user, String loginScope, String sessionId) {
        // 1. 签发 access token
        String accessToken = jwtIssuer.issueToken(user, loginScope, sessionId);

        // 2. 签发 refresh token（同时把 JTI 存 Redis）
        String refreshToken = jwtIssuer.issueRefreshToken(user, loginScope, sessionId);

        // 3. 写 Cookie（记住我 7 天，否则会话级）
        int maxAge = Boolean.TRUE.equals(user.getRememberMe())
                ? (int) authProperties.getJwt().getRememberMeTtl().toSeconds()
                : -1;
        String cookieName = AuthConstants.LOGIN_SCOPE_ADMIN.equals(loginScope)
                ? AuthConstants.ADMIN_REFRESH_HEADER
                : AuthConstants.REFRESH_HEADER;
        WebUtils.cookieBuilder()
                .name(cookieName)
                .value(refreshToken)
                .maxAge(maxAge)
                .httpOnly(true)
                .build();

        return accessToken;
    }

    /** 登出时撤销 refresh token 对应的管理端会话和 JTI。 */
    private void revokeRefreshCookie(String cookieName) {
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
        LoginUserDTO user = jwtIssuer.inspectRefreshToken(decodedToken);
        if (user != null && AuthConstants.LOGIN_SCOPE_ADMIN.equals(user.getLoginScope())) {
            adminSessionService.revoke(user.getUserId(), user.getSessionId());
        }
        jwtIssuer.cleanRefreshToken(decodedToken);
    }

    private void clearRefreshCookies() {
        WebUtils.cookieBuilder()
                .name(AuthConstants.REFRESH_HEADER)
                .value("")
                .maxAge(0)
                .httpOnly(true)
                .build();
        WebUtils.cookieBuilder()
                .name(AuthConstants.ADMIN_REFRESH_HEADER)
                .value("")
                .maxAge(0)
                .httpOnly(true)
                .build();
    }
}
