package com.tjxt.tjauth.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjauth.Entity.SecurityAuditLog;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 安全审计日志 Mapper。
 */
@Mapper
public interface SecurityAuditLogMapper extends BaseMapper<SecurityAuditLog> {

    /**
     * 分批删除指定时间之前的日志。
     *
     * @param threshold 截止时间（不含）
     * @param limit     单批最多删除条数
     * @return 实际删除条数
     */
    @Delete("DELETE FROM security_audit_log WHERE created_at < #{threshold} LIMIT #{limit}")
    int deleteBefore(@Param("threshold") LocalDateTime threshold, @Param("limit") int limit);
}
