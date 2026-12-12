package com.tjxt.tjauth.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjauth.Entity.SecurityAuditLog;
import com.tjxt.tjauth.Model.Dto.SecurityAuditLogQuery;
import com.tjxt.tjauth.Model.Vo.SecurityAuditLogVO;
import com.tjxt.tjcommon.Model.Dto.PageDTO;

import java.time.LocalDateTime;

/**
 * 安全审计日志服务。
 */
public interface ISecurityAuditLogService extends IService<SecurityAuditLog> {

    /**
     * 分批删除指定时间之前的日志。
     *
     * @param threshold 截止时间（不含）
     * @param limit     单批删除条数
     * @return 实际删除条数
     */
    int deleteBefore(LocalDateTime threshold, int limit);

    /**
     * 分页查询审计日志。
     *
     * @param query 查询条件
     * @return 分页结果
     */
    PageDTO<SecurityAuditLogVO> pageAuditLogs(SecurityAuditLogQuery query);
}
