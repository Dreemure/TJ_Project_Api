package com.tjxt.tjauth.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjauth.Entity.SecurityAuditLog;
import com.tjxt.tjauth.Mapper.SecurityAuditLogMapper;
import com.tjxt.tjauth.Model.Dto.SecurityAuditLogQuery;
import com.tjxt.tjauth.Model.Vo.SecurityAuditLogVO;
import com.tjxt.tjauth.Service.ISecurityAuditLogService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;

/**
 * 安全审计日志服务实现。
 */
@Service
public class SecurityAuditLogServiceImpl
        extends ServiceImpl<SecurityAuditLogMapper, SecurityAuditLog>
        implements ISecurityAuditLogService {

    private static final long MAX_PAGE_SIZE = 200;

    @Override
    public int deleteBefore(LocalDateTime threshold, int limit) {
        return baseMapper.deleteBefore(threshold, limit);
    }

    @Override
    public PageDTO<SecurityAuditLogVO> pageAuditLogs(SecurityAuditLogQuery query) {
        long pageNo = query.getPageNo() == null ? 1 : query.getPageNo();
        long pageSize = query.getPageSize() == null ? 20 : Math.min(query.getPageSize(), MAX_PAGE_SIZE);
        LambdaQueryWrapper<SecurityAuditLog> wrapper = new LambdaQueryWrapper<SecurityAuditLog>()
                .eq(StringUtils.hasText(query.getEvent()), SecurityAuditLog::getEvent, query.getEvent())
                .ge(query.getStartTime() != null, SecurityAuditLog::getCreatedAt, query.getStartTime())
                .lt(query.getEndTime() != null, SecurityAuditLog::getCreatedAt, query.getEndTime())
                .orderByDesc(SecurityAuditLog::getCreatedAt)
                .orderByDesc(SecurityAuditLog::getId);
        Page<SecurityAuditLog> page = page(new Page<>(pageNo, pageSize), wrapper);
        return new PageDTO<>(page.getTotal(), page.getPages(),
                page.getRecords().stream().map(SecurityAuditLogVO::new).toList());
    }
}
