package com.tjxt.tjauth.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjauth.Entity.ClientErrorLog;
import com.tjxt.tjauth.Mapper.ClientErrorLogMapper;
import com.tjxt.tjauth.Model.Dto.ClientErrorLogQuery;
import com.tjxt.tjauth.Model.Dto.ClientErrorReportDTO;
import com.tjxt.tjauth.Model.Vo.ClientErrorLogVO;
import com.tjxt.tjauth.Service.IClientErrorLogService;
import com.tjxt.tjauth.Service.RefreshRateLimiter;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Model.Response.PageQuery;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;

/**
 * 前端错误日志服务实现。
 * 说明：
 *   - app 只允许 portal / admin，其他来源静默丢弃，避免被当作任意日志写入接口
 *   - 单条 message / stack / url / user_agent 按列宽截断，保证超长内容也能落库
 *   - 同一 IP 每分钟最多 30 条，复用 Redis 固定窗口限流器；超限静默丢弃（接口仍返回 204）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ClientErrorLogServiceImpl
        extends ServiceImpl<ClientErrorLogMapper, ClientErrorLog>
        implements IClientErrorLogService {

    /** 允许上报的来源应用 */
    public static final Set<String> ALLOWED_APPS = Set.of("portal", "admin");
    /** message 列宽 */
    public static final int MAX_MESSAGE_LENGTH = 500;
    /** stack 最大保留长度（列类型为 text，按需求限制 4000） */
    public static final int MAX_STACK_LENGTH = 4000;
    /** url 列宽 */
    public static final int MAX_URL_LENGTH = 255;
    /** user_agent 列宽 */
    public static final int MAX_USER_AGENT_LENGTH = 255;
    /** 单 IP 每分钟上报上限 */
    public static final int RATE_LIMIT_PER_MINUTE = 30;

    private static final long RATE_LIMIT_WINDOW_SECONDS = 60L;
    private static final String RATE_LIMIT_KEY_PREFIX = "tj:auth:rl:client-error:ip:";
    private static final long MAX_PAGE_SIZE = 200;
    private static final String DEFAULT_LEVEL = "error";
    private static final String UNKNOWN_IP = "unknown";

    private final RefreshRateLimiter refreshRateLimiter;

    @Override
    public boolean report(ClientErrorReportDTO report, String ip, String userAgent, Long userId) {
        if (report == null) {
            return false;
        }
        String app = normalizeApp(report.getApp());
        if (app == null) {
            // 非 portal / admin 的来源直接丢弃（调用方仍收到 204，避免暴露接口细节）
            return false;
        }
        String clientIp = StringUtils.hasText(ip) ? ip.trim() : UNKNOWN_IP;
        if (!refreshRateLimiter.allow(RATE_LIMIT_KEY_PREFIX + clientIp,
                RATE_LIMIT_PER_MINUTE, RATE_LIMIT_WINDOW_SECONDS)) {
            return false;
        }
        ClientErrorLog entity = new ClientErrorLog()
                .setApp(app)
                .setLevel(normalizeLevel(report.getLevel()))
                .setMessage(truncate(
                        StringUtils.hasText(report.getMessage()) ? report.getMessage().trim() : "unknown error",
                        MAX_MESSAGE_LENGTH))
                .setStack(truncate(report.getStack(), MAX_STACK_LENGTH))
                .setUrl(truncate(report.getUrl(), MAX_URL_LENGTH))
                .setUserId(userId)
                .setUserAgent(truncate(userAgent, MAX_USER_AGENT_LENGTH))
                .setCreatedAt(LocalDateTime.now());
        try {
            return save(entity);
        } catch (RuntimeException e) {
            // 错误上报是旁路能力，写库失败只记录日志，不影响前端（也避免给匿名接口暴露 500 细节）
            log.warn("前端错误日志写入失败：app={}, level={}, message={}",
                    entity.getApp(), entity.getLevel(), entity.getMessage(), e);
            return false;
        }
    }

    @Override
    public PageDTO<ClientErrorLogVO> pageClientErrors(ClientErrorLogQuery query) {
        long pageNo = query.getPageNo() == null ? 1 : Math.max(query.getPageNo(), 1);
        long pageSize = query.getPageSize() == null
                ? PageQuery.DEFAULT_PAGE_SIZE
                : Math.min(Math.max(query.getPageSize(), 1), MAX_PAGE_SIZE);
        String app = normalizeFilterValue(query.getApp());
        String level = normalizeFilterValue(query.getLevel());
        LambdaQueryWrapper<ClientErrorLog> wrapper = new LambdaQueryWrapper<ClientErrorLog>()
                .eq(app != null, ClientErrorLog::getApp, app)
                .eq(level != null, ClientErrorLog::getLevel, level)
                .ge(query.getStartTime() != null, ClientErrorLog::getCreatedAt, query.getStartTime())
                .lt(query.getEndTime() != null, ClientErrorLog::getCreatedAt, query.getEndTime())
                .orderByDesc(ClientErrorLog::getCreatedAt)
                .orderByDesc(ClientErrorLog::getId);
        Page<ClientErrorLog> page = page(new Page<>(pageNo, pageSize), wrapper);
        return new PageDTO<>(page.getTotal(), page.getPages(),
                page.getRecords().stream().map(ClientErrorLogVO::new).toList());
    }

    @Override
    public int deleteBefore(LocalDateTime threshold, int limit) {
        return baseMapper.deleteBefore(threshold, Math.max(1, limit));
    }

    @Override
    public long countAll() {
        return baseMapper.countAll();
    }

    /**
     * 规范化来源应用：去空格、转小写，只允许 portal / admin。
     *
     * @param app 原始 app
     * @return 合法时返回规范化值，否则返回 null
     */
    private static String normalizeApp(String app) {
        if (!StringUtils.hasText(app)) {
            return null;
        }
        String normalized = app.trim().toLowerCase(Locale.ROOT);
        return ALLOWED_APPS.contains(normalized) ? normalized : null;
    }

    /**
     * 规范化级别：空白默认 error，最长保留 8 个字符（列宽限制）。
     *
     * @param level 原始级别
     * @return 规范化后的级别
     */
    private static String normalizeLevel(String level) {
        if (!StringUtils.hasText(level)) {
            return DEFAULT_LEVEL;
        }
        return truncate(level.trim().toLowerCase(Locale.ROOT), 8);
    }

    /**
     * 查询条件值规范化，空白返回 null（表示不过滤）。
     *
     * @param value 原始查询值
     * @return 去空格、转小写后的值或 null
     */
    private static String normalizeFilterValue(String value) {
        return StringUtils.hasText(value) ? value.trim().toLowerCase(Locale.ROOT) : null;
    }

    /**
     * 按最大长度截断字符串。
     *
     * @param value     原始值，可为 null
     * @param maxLength 最大长度
     * @return 截断后的值（null 原样返回）
     */
    static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
