package com.tjxt.tjauth.Controller;

import com.tjxt.tjauth.Constants.AuthConstants;
import com.tjxt.tjauth.Model.Dto.WxLoginFormDTO;
import com.tjxt.tjauth.Model.Vo.AdminSessionVO;
import com.tjxt.tjauth.Service.WebSessionService;
import com.tjxt.tjauth.Service.IAccountService;
import com.tjxt.tjauth.Utils.DpopProofService;
import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.WebUtils;
import com.tjxt.tjmicroservice.Model.Dto.User.LoginFormDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static org.yaml.snakeyaml.util.UriEncoder.decode;


/**
 * 账户登录相关接口。
 * 职责：
 *   - 前台/管理端登录，返回 access token
 *   - 登出，清理 refresh token 的 Redis JTI + 清除 Cookie
 *   - 刷新 token，用 refresh token 换新的 access token
 * 说明：
 *   - access token 通过响应体返回，前端存入 localStorage 并放入 Authorization 头
 *   - refresh token 通过 HttpOnly Cookie 保存，前端无法通过 JS 读取（防 XSS）
 *
 * @author Dream
 */
@RestController
@RequestMapping("/v2/accounts")
@Tag(name = "账户管理")
@RequiredArgsConstructor
public class AccountController {

    private final IAccountService accountService;
    private final WebSessionService adminSessionService;
    private final DpopProofService dpopProofService;

    /**
     * 前台登录。
     * @param loginFormDTO 调用方传入的登录表单数据
     * @param dpop DPoP 证明（可空；{@code tj.auth.dpop.required=false} 时允许不带）
     * @return 生成或查询得到的账号文本
     */
    @Operation(summary = "登录并获取token")
    @PostMapping("/login")
    public String loginByPw(@RequestBody LoginFormDTO loginFormDTO,
                            @RequestHeader(value = AuthConstants.DPOP_HEADER, required = false) String dpop) {
        String jkt = dpopProofService.verify(dpop, "POST", "/v2/accounts/login");
        return accountService.login(loginFormDTO, false, jkt);
    }

    /**
     * 管理端登录。
     * @param loginFormDTO 调用方传入的登录表单数据
     * @param dpop DPoP 证明（可空；{@code tj.auth.dpop.required=false} 时允许不带）
     * @return 生成或查询得到的管理端登录文本
     */
    @Operation(summary = "管理端登录并获取token")
    @PostMapping("/admin/login")
    public String adminLoginByPw(@RequestBody LoginFormDTO loginFormDTO,
                                 @RequestHeader(value = AuthConstants.DPOP_HEADER, required = false) String dpop) {
        String jkt = dpopProofService.verify(dpop, "POST", "/v2/accounts/admin/login");
        return accountService.login(loginFormDTO, true, jkt);
    }

    /**
     * Java 侧微信登录入口，保留作学习参考。
     * <p>code 登录要求先绑定 openid，手机号登录由服务端获取 access_token 换取手机号；刷新令牌走 Cookie。
     * <p>当前小程序登录使用 BFF，详见 docs/security/authentication.md。
     * @param form 提交的微信登录表单信息
     * @return 生成或查询得到的微信登录文本
     */
    @Operation(summary = "小程序登录并获取token")
    @PostMapping("/wx/login")
    public String wxLogin(@RequestBody WxLoginFormDTO form) {
        return accountService.wxLogin(form);
    }

    /**
     * 已登录学生绑定微信，之后可直接使用 code 登录。
     *
     * @param form 提交的微信登录表单信息
     * @param user 调用方传入的登录用户数据
     */
    @Operation(summary = "绑定微信小程序账号")
    @PostMapping("/wx/bind")
    public void bindWx(@RequestBody WxLoginFormDTO form,
                       @AuthenticationPrincipal LoginUserDTO user) {
        if (user == null || user.getUserId() == null) {
            throw new BadRequestException("请先登录后再绑定微信");
        }
        accountService.bindWxOpenid(form, user.getUserId());
    }

    /**
     * 登出。
     * @param user 调用方传入的登录用户数据
     */
    @Operation(summary = "退出登录")
    @PostMapping("/logout")
    public void logout(@AuthenticationPrincipal LoginUserDTO user) {
        accountService.logout(AuthConstants.LOGIN_SCOPE_USER, user);
    }

    /**
     * 退出管理端登录。
     *
     * @param user 调用方传入的登录用户数据
     */
    @Operation(summary = "退出管理端登录")
    @PostMapping("/admin/logout")
    public void logoutAdmin(@AuthenticationPrincipal LoginUserDTO user) {
        accountService.logout(AuthConstants.LOGIN_SCOPE_ADMIN, user);
    }

    /**
     * 用学生端续期凭证刷新登录令牌。
     *
     * @param studentToken 传入的student令牌
     * @param dpop DPoP 证明（可空；{@code tj.auth.dpop.required=false} 时允许不带）
     * @return 生成或查询得到的用户令牌
     */
    @Operation(summary = "前台刷新token")
    @PostMapping("/refresh")
    public String refreshUserToken(
            @CookieValue(value = AuthConstants.REFRESH_HEADER, required = false) String studentToken,
            @RequestHeader(value = AuthConstants.DPOP_HEADER, required = false) String dpop) {
        String jkt = dpopProofService.verify(dpop, "POST", "/v2/accounts/refresh");
        if (studentToken == null) {
            throw new BadRequestException("登录超时");
        }
        return accountService.refreshToken(decode(studentToken), false, jkt);
    }

    /**
     * 用管理端续期凭证刷新登录令牌。
     *
     * @param adminToken 传入的管理端令牌
     * @param dpop DPoP 证明（可空；{@code tj.auth.dpop.required=false} 时允许不带）
     * @return 生成或查询得到的管理端令牌
     */
    @Operation(summary = "管理端刷新token")
    @PostMapping("/admin/refresh")
    public String refreshAdminToken(
            @CookieValue(value = AuthConstants.ADMIN_REFRESH_HEADER, required = false) String adminToken,
            @RequestHeader(value = AuthConstants.DPOP_HEADER, required = false) String dpop) {
        String jkt = dpopProofService.verify(dpop, "POST", "/v2/accounts/admin/refresh");
        if (adminToken == null) {
            throw new BadRequestException("登录超时");
        }
        return accountService.refreshToken(decode(adminToken), true, jkt);
    }

    /**
     * 查询当前管理员的在线会话。
     *
     * @param user 调用方传入的登录用户数据
     * @return 管理端会话列表
     */
    @Operation(summary = "查询当前管理员的在线会话")
    @GetMapping("/admin/sessions")
    public List<AdminSessionVO> adminSessions(@AuthenticationPrincipal LoginUserDTO user) {
        requireAdmin(user);
        return adminSessionService.list(user.getUserId(), user.getSessionId());
    }

    /**
     * 撤销指定管理端会话。
     *
     * @param sessionId 会话标识
     * @param user 调用方传入的登录用户数据
     */
    @Operation(summary = "撤销指定管理端会话")
    @DeleteMapping("/admin/sessions/{sessionId}")
    public void revokeAdminSession(@PathVariable("sessionId") String sessionId,
                                   @AuthenticationPrincipal LoginUserDTO user) {
        requireAdmin(user);
        boolean removed = adminSessionService.revoke(user.getUserId(), sessionId);
        if (!removed) {
            throw new BadRequestException("会话不存在或已被撤销");
        }
        if (sessionId.equals(user.getSessionId())) {
            accountService.logout(AuthConstants.LOGIN_SCOPE_ADMIN, user);
        }
    }

    /**
     * 撤销同一管理员的其他登录会话。
     *
     * @param user 调用方传入的登录用户数据
     * @return 本次撤销的其他登录会话数量
     */
    @Operation(summary = "退出其他管理端设备")
    @DeleteMapping("/admin/sessions/others")
    public int revokeOtherAdminSessions(@AuthenticationPrincipal LoginUserDTO user) {
        requireAdmin(user);
        return adminSessionService.revokeOthers(user.getUserId(), user.getSessionId());
    }

    /**
     * 撤销当前管理员的全部登录会话。
     *
     * @param user 调用方传入的登录用户数据
     * @return 本次撤销的登录会话数量
     */
    @Operation(summary = "退出全部管理端设备")
    @DeleteMapping("/admin/sessions")
    public int revokeAllAdminSessions(@AuthenticationPrincipal LoginUserDTO user) {
        requireAdmin(user);
        int count = adminSessionService.revokeAll(user.getUserId());
        accountService.logout(AuthConstants.LOGIN_SCOPE_ADMIN, user);
        return count;
    }

    /**
     * 查询当前门户用户的在线会话。
     *
     * @param user 登录用户
     * @return 门户端会话列表
     */
    @Operation(summary = "查询当前门户用户的在线会话")
    @GetMapping("/sessions")
    public List<AdminSessionVO> sessions(@AuthenticationPrincipal LoginUserDTO user) {
        return adminSessionService.list(user.getUserId(), user.getSessionId(), false);
    }

    /**
     * 撤销指定门户会话；撤销当前会话时会同时退出登录。
     *
     * @param sessionId 会话标识
     * @param user 登录用户
     */
    @Operation(summary = "撤销指定门户会话")
    @DeleteMapping("/sessions/{sessionId}")
    public void revokeSession(@PathVariable("sessionId") String sessionId,
                              @AuthenticationPrincipal LoginUserDTO user) {
        boolean removed = adminSessionService.revoke(user.getUserId(), sessionId);
        if (!removed) {
            throw new BadRequestException("会话不存在或已被撤销");
        }
        if (sessionId.equals(user.getSessionId())) {
            accountService.logout(AuthConstants.LOGIN_SCOPE_USER, user);
        }
    }

    /**
     * 退出其他门户设备。
     *
     * @param user 登录用户
     * @return 本次撤销的会话数
     */
    @Operation(summary = "退出其他门户设备")
    @DeleteMapping("/sessions/others")
    public int revokeOtherSessions(@AuthenticationPrincipal LoginUserDTO user) {
        return adminSessionService.revokeOthers(user.getUserId(), user.getSessionId(), false);
    }

    /**
     * 退出全部门户设备。
     *
     * @param user 登录用户
     * @return 本次撤销的会话数
     */
    @Operation(summary = "退出全部门户设备")
    @DeleteMapping("/sessions")
    public int revokeAllSessions(@AuthenticationPrincipal LoginUserDTO user) {
        int count = adminSessionService.revokeAll(user.getUserId(), false);
        accountService.logout(AuthConstants.LOGIN_SCOPE_USER, user);
        return count;
    }

    private void requireAdmin(LoginUserDTO user) {
        if (user == null || !AuthConstants.LOGIN_SCOPE_ADMIN.equals(user.getLoginScope())) {
            throw new ForbiddenException("仅管理端会话可访问");
        }
    }
}
