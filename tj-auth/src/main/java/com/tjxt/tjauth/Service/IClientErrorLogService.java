package com.tjxt.tjauth.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjauth.Entity.ClientErrorLog;
import com.tjxt.tjauth.Model.Dto.ClientErrorLogQuery;
import com.tjxt.tjauth.Model.Dto.ClientErrorReportDTO;
import com.tjxt.tjauth.Model.Vo.ClientErrorLogVO;
import com.tjxt.tjcommon.Model.Dto.PageDTO;

import java.time.LocalDateTime;

/**
 * 前端错误日志服务。
 */
public interface IClientErrorLogService extends IService<ClientErrorLog> {

    /**
     * 记录一条前端错误（尽力而为，失败不影响调用方）。
     *
     * @param report    上报内容
     * @param ip        客户端 IP，用于限流
     * @param userAgent 浏览器 User-Agent
     * @param userId    登录用户 ID，可为 null
     * @return 是否真正落库（app 非法、被限流、写入失败均返回 false）
     */
    boolean report(ClientErrorReportDTO report, String ip, String userAgent, Long userId);

    /**
     * 分页查询前端错误日志。
     *
     * @param query 查询条件
     * @return 分页结果
     */
    PageDTO<ClientErrorLogVO> pageClientErrors(ClientErrorLogQuery query);

    /**
     * 分批删除指定时间之前的日志（保留期清理）。
     *
     * @param threshold 截止时间（不含）
     * @param limit     单批最多删除条数
     * @return 实际删除条数
     */
    int deleteBefore(LocalDateTime threshold, int limit);

    /**
     * 统计表总行数，用于表规模指标。
     *
     * @return 当前行数
     */
    long countAll();
}
