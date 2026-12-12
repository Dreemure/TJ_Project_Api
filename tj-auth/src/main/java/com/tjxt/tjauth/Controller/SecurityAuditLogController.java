package com.tjxt.tjauth.Controller;

import com.tjxt.tjauth.Model.Dto.SecurityAuditLogQuery;
import com.tjxt.tjauth.Model.Vo.SecurityAuditLogVO;
import com.tjxt.tjauth.Service.ISecurityAuditLogService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端安全审计日志查询。
 */
@RestController
@RequestMapping("/v2/audit-logs")
@Tag(name = "审计日志接口")
@RequiredArgsConstructor
public class SecurityAuditLogController {

    private final ISecurityAuditLogService auditLogService;

    /**
     * 按事件类型和时间范围分页查询审计日志。
     *
     * @param query 查询条件
     * @return 分页结果
     */
    @Operation(summary = "分页查询审计日志")
    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping
    public PageDTO<SecurityAuditLogVO> listAuditLogs(@Valid SecurityAuditLogQuery query) {
        return auditLogService.pageAuditLogs(query);
    }
}
