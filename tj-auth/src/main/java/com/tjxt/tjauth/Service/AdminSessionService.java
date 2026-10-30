package com.tjxt.tjauth.Service;

import cn.hutool.json.JSONUtil;
import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Model.Entity.AdminSession;
import com.tjxt.tjauth.Model.Vo.AdminSessionVO;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjcommon.Utils.JsonUtils;
import com.tjxt.tjcommon.Utils.WebUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static com.tjxt.tjcommon.Constants.AuthConstants.AUTH_ADMIN_SESSION_KEY_PREFIX;
import static com.tjxt.tjcommon.Constants.AuthConstants.AUTH_ADMIN_USER_SESSION_KEY_PREFIX;

/**
 * 管理端服务端会话仓库。
 *
 * <p>会话详情用于网关校验和在线设备展示；用户会话索引用于"查看全部会话"和
 * "退出其他设备"。门户和小程序仍保持原有的无状态 JWT 行为。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminSessionService {

    private final StringRedisTemplate stringRedisTemplate;
    private final AuthProperties authProperties;

    /** 创建管理端会话；TTL 与 refresh token 的生命周期保持一致。 */
    public AdminSession create(LoginUserDTO user) {
        long now = System.currentTimeMillis();
        Duration ttl = authProperties.getJwt().getRefreshTtl();
        var session = new AdminSession();
        session.setId(UUID.randomUUID().toString());
        session.setUserId(user.getUserId());
        session.setRoleId(user.getRoleId());
        session.setRoleName(user.getRoleName());
        session.setRememberMe(Boolean.TRUE.equals(user.getRememberMe()));
        session.setCreatedAt(now);
        session.setLastActiveAt(now);
        session.setExpiresAt(now + ttl.toMillis());
        session.setIp(resolveClientIp());
        session.setUserAgent(truncate(WebUtils.getHeader("User-Agent"), 300));

        save(session, ttl);
        stringRedisTemplate.opsForSet().add(userKey(user.getUserId()), session.getId());
        stringRedisTemplate.expire(userKey(user.getUserId()),
                ttl.plusHours(1).toMillis(), TimeUnit.MILLISECONDS);
        return session;
    }

    /** 判断会话是否仍存在。 */
    public boolean isActive(String sessionId) {
        if (!StringUtils.hasText(sessionId)) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(stringRedisTemplate.hasKey(sessionKey(sessionId)));
        } catch (Exception e) {
            // 管理端会话校验失败时按失效处理，避免 Redis 故障把已撤销会话重新放行。
            log.error("管理端会话校验失败，sessionId={}", sessionId, e);
            return false;
        }
    }

    /** 刷新会话的最后活跃时间和绝对过期时间。 */
    public AdminSession touch(String sessionId) {
        AdminSession session = find(sessionId);
        if (session == null) {
            return null;
        }
        Duration ttl = authProperties.getJwt().getRefreshTtl();
        long now = System.currentTimeMillis();
        session.setLastActiveAt(now);
        session.setExpiresAt(now + ttl.toMillis());
        save(session, ttl);
        stringRedisTemplate.expire(userKey(session.getUserId()),
                ttl.plusHours(1).toMillis(), TimeUnit.MILLISECONDS);
        return session;
    }

    /** 查询某个用户仍存在的会话；顺带清理索引里的过期 ID。 */
    public List<AdminSessionVO> list(Long userId, String currentSessionId) {
        var ids = stringRedisTemplate.opsForSet().members(userKey(userId));
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }

        List<String> sessionIds = new ArrayList<>(ids);
        List<String> keys = sessionIds.stream().map(this::sessionKey).toList();
        List<String> values = stringRedisTemplate.opsForValue().multiGet(keys);
        if (values == null) {
            return List.of();
        }

        List<AdminSessionVO> result = new ArrayList<>();
        for (int i = 0; i < sessionIds.size(); i++) {
            String sessionId = sessionIds.get(i);
            String json = i < values.size() ? values.get(i) : null;
            if (!StringUtils.hasText(json)) {
                stringRedisTemplate.opsForSet().remove(userKey(userId), sessionId);
                continue;
            }
            try {
                AdminSession session = JSONUtil.toBean(json, AdminSession.class);
                result.add(toVO(session, sessionId.equals(currentSessionId)));
            } catch (Exception e) {
                log.warn("管理端会话数据解析失败，sessionId={}", sessionId, e);
            }
        }
        result.sort(Comparator.comparing(AdminSessionVO::getLastActiveAt).reversed());
        return result;
    }

    /** 撤销指定会话，并校验会话归属，防止跨用户删除。 */
    public boolean revoke(Long userId, String sessionId) {
        AdminSession session = find(sessionId);
        if (session == null || !userId.equals(session.getUserId())) {
            return false;
        }
        remove(session);
        return true;
    }

    /** 撤销当前用户除当前会话外的全部会话。 */
    public int revokeOthers(Long userId, String currentSessionId) {
        return revokeMatching(userId, sessionId -> !sessionId.equals(currentSessionId));
    }

    /** 撤销当前用户全部会话，包括当前会话。 */
    public int revokeAll(Long userId) {
        return revokeMatching(userId, ignored -> true);
    }

    public AdminSession find(String sessionId) {
        if (!StringUtils.hasText(sessionId)) {
            return null;
        }
        String json = stringRedisTemplate.opsForValue().get(sessionKey(sessionId));
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return JSONUtil.toBean(json, AdminSession.class);
        } catch (Exception e) {
            log.warn("管理端会话数据解析失败，sessionId={}", sessionId, e);
            return null;
        }
    }

    private int revokeMatching(Long userId, java.util.function.Predicate<String> predicate) {
        var ids = stringRedisTemplate.opsForSet().members(userKey(userId));
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (String sessionId : ids) {
            if (!predicate.test(sessionId)) {
                continue;
            }
            AdminSession session = find(sessionId);
            if (session != null && userId.equals(session.getUserId())) {
                remove(session);
                count++;
            } else {
                stringRedisTemplate.opsForSet().remove(userKey(userId), sessionId);
            }
        }
        return count;
    }

    private void save(AdminSession session, Duration ttl) {
        stringRedisTemplate.opsForValue().set(sessionKey(session.getId()),
                JsonUtils.toJsonStr(session), ttl.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void remove(AdminSession session) {
        stringRedisTemplate.delete(sessionKey(session.getId()));
        stringRedisTemplate.opsForSet().remove(userKey(session.getUserId()), session.getId());
    }

    private AdminSessionVO toVO(AdminSession session, boolean current) {
        var vo = new AdminSessionVO();
        vo.setId(session.getId());
        vo.setCurrent(current);
        vo.setCreatedAt(Instant.ofEpochMilli(session.getCreatedAt()).toString());
        vo.setLastActiveAt(Instant.ofEpochMilli(session.getLastActiveAt()).toString());
        vo.setExpiresAt(Instant.ofEpochMilli(session.getExpiresAt()).toString());
        vo.setIp(session.getIp());
        vo.setUserAgent(session.getUserAgent());
        vo.setRoleName(session.getRoleName());
        return vo;
    }

    private String sessionKey(String sessionId) {
        return AUTH_ADMIN_SESSION_KEY_PREFIX + sessionId;
    }

    private String userKey(Long userId) {
        return AUTH_ADMIN_USER_SESSION_KEY_PREFIX + userId;
    }

    private String resolveClientIp() {
        String clientIp = WebUtils.getHeader(
                com.tjxt.tjcommon.Constants.AuthConstants.CLIENT_IP_HEADER);
        if (StringUtils.hasText(clientIp)) {
            return truncate(clientIp, 64);
        }
        return truncate(WebUtils.getRemoteAddr(), 64);
    }

    private String truncate(String value, int maxLength) {
        if (!StringUtils.hasText(value)) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
