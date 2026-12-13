package com.tjxt.tjauth.Controller;

import com.tjxt.tjauth.Model.Dto.ClientErrorLogQuery;
import com.tjxt.tjauth.Model.Dto.ClientErrorReportDTO;
import com.tjxt.tjauth.Model.Vo.ClientErrorLogVO;
import com.tjxt.tjauth.Service.IClientErrorLogService;
import com.tjxt.tjcommon.Constants.AuthConstants;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.JsonUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 前端错误日志接口。
 * 说明：
 *   - POST /v2/client-errors 匿名可用：只做“尽力记录”，无论成功、被限流还是 app 非法都返回 204，
 *     避免上报接口自身报错在前端制造二次噪音
 *   - GET /v2/client-errors 需要 system:error:view 权限或 ADMIN 角色
 *   - sendBeacon 无法设置 application/json（会触发跨域预检），因此额外提供 text/plain 的 JSON 入口
 */
@Slf4j
@RestController
@RequestMapping("/v2/client-errors")
@Tag(name = "前端错误上报", description = "portal / admin 匿名上报，管理端分页查询")
@RequiredArgsConstructor
public class ClientErrorLogController {

    private final IClientErrorLogService clientErrorLogService;

    /**
     * 上报前端错误（axios / fetch 使用 application/json）。
     *
     * @param report    上报内容
     * @param request   原始请求，用于取 IP 和 User-Agent
     * @param loginUser 登录用户，匿名请求为 null
     * @return 恒为 204
     */
    @Operation(summary = "上报前端错误（匿名）",
            description = "限制 app 枚举，message/stack 超长截断；同一 IP 每分钟最多 30 条，超限静默丢弃并返回 204")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> report(@RequestBody(required = false) ClientErrorReportDTO report,
                                       HttpServletRequest request,
                                       @AuthenticationPrincipal LoginUserDTO loginUser) {
        submit(report, request, loginUser);
        return ResponseEntity.noContent().build();
    }

    /**
     * 上报前端错误（navigator.sendBeacon 使用 text/plain 提交 JSON 字符串，避免跨域预检）。
     *
     * @param body      JSON 字符串
     * @param request   原始请求
     * @param loginUser 登录用户，匿名请求为 null
     * @return 恒为 204
     */
    @Operation(summary = "上报前端错误（sendBeacon）",
            description = "sendBeacon 以 text/plain 提交 JSON 字符串，服务端解析后与 JSON 入口逻辑一致")
    @PostMapping(consumes = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<Void> reportByBeacon(@RequestBody(required = false) String body,
                                               HttpServletRequest request,
                                               @AuthenticationPrincipal LoginUserDTO loginUser) {
        submit(parseReport(body), request, loginUser);
        return ResponseEntity.noContent().build();
    }

    /**
     * 分页查询前端错误日志。
     *
     * @param query 查询条件：app / level / 时间范围 / 分页
     * @return 分页结果
     */
    @Operation(summary = "分页查询前端错误日志")
    @PreAuthorize("hasAuthority('system:error:view') or hasRole('ADMIN')")
    @GetMapping
    public PageDTO<ClientErrorLogVO> page(ClientErrorLogQuery query) {
        return clientErrorLogService.pageClientErrors(query);
    }

    /**
     * 统一提交入口：吞掉所有异常，保证上报接口永不向前端返回错误。
     *
     * @param report    上报内容
     * @param request   原始请求
     * @param loginUser 登录用户
     */
    private void submit(ClientErrorReportDTO report, HttpServletRequest request, LoginUserDTO loginUser) {
        try {
            Long userId = loginUser == null ? null : loginUser.getUserId();
            clientErrorLogService.report(report, resolveClientIp(request),
                    request.getHeader(HttpHeaders.USER_AGENT), userId);
        } catch (RuntimeException e) {
            log.warn("前端错误上报处理异常（已忽略）", e);
        }
    }

    /**
     * 解析 sendBeacon 提交的 JSON 字符串，非法内容返回 null（静默丢弃）。
     *
     * @param body JSON 字符串
     * @return 解析结果或 null
     */
    private static ClientErrorReportDTO parseReport(String body) {
        if (!StringUtils.hasText(body)) {
            return null;
        }
        try {
            return JsonUtils.toBean(body, ClientErrorReportDTO.class);
        } catch (RuntimeException e) {
            log.debug("前端错误上报内容不是合法 JSON，已丢弃");
            return null;
        }
    }

    /**
     * 解析客户端 IP：优先网关覆盖写入的 x-client-ip，其次 X-Forwarded-For 首段、X-Real-IP，最后 remoteAddr。
     *
     * @param request 原始请求
     * @return 客户端 IP
     */
    private static String resolveClientIp(HttpServletRequest request) {
        String clientIp = request.getHeader(AuthConstants.CLIENT_IP_HEADER);
        if (StringUtils.hasText(clientIp)) {
            return clientIp.trim();
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            String first = forwarded.split(",")[0].trim();
            if (StringUtils.hasText(first)) {
                return first;
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }
        return request.getRemoteAddr();
    }
}
