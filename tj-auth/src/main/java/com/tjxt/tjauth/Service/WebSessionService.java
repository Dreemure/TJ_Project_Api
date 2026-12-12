package com.tjxt.tjauth.Service;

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

import static com.tjxt.tjcommon.Constants.AuthConstants.ACCOUNT_SESSIONS_REVOKED_AT;
import static com.tjxt.tjcommon.Constants.AuthConstants.AUTH_ADMIN_SESSION_KEY_PREFIX;
import static com.tjxt.tjcommon.Constants.AuthConstants.AUTH_ADMIN_USER_SESSION_KEY_PREFIX;
import static com.tjxt.tjcommon.Constants.AuthConstants.AUTH_PORTAL_USER_SESSION_KEY_PREFIX;

/**
 * Web 登录会话仓库。管理端额外维护用于设备管理的用户会话索引。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebSessionService {

    private final StringRedisTemplate stringRedisTemplate;
    private final AuthProperties authProperties;

    /**
     * 创建 Web 会话，过期时间从首次登录开始计算。
     *
     * @param user 调用方传入的登录用户数据
     * @param admin 是否使用管理端查询范围
     * @return 管理端会话
     */
    public AdminSession create(LoginUserDTO user, boolean admin) {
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
        stringRedisTemplate.opsForSet().add(userKey(user.getUserId(), admin), session.getId());
        stringRedisTemplate.expire(userKey(user.getUserId(), admin), ttl.plusHours(1));
        return session;
    }

    /**
     * 判断会话是否仍存在。
     *
     * @param sessionId 会话标识
     * @return 满足该校验条件时为 {@code true}
     */
    public boolean isActive(String sessionId) {
        if (!StringUtils.hasText(sessionId)) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(stringRedisTemplate.hasKey(sessionKey(sessionId)));
        } catch (Exception e) {
            log.error("Web 会话校验失败，sessionId={}", sessionId, e);
            return false;
        }
    }

    /**
     * 只续期仍存在的会话，并保留首次登录时确定的到期时间。
     *
     * @param sessionId 会话标识
     * @return 管理端会话
     */
    public AdminSession touch(String sessionId) {
        AdminSession session = find(sessionId);
        if (session == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        long expiresAt = session.getCreatedAt() + authProperties.getJwt().getRefreshTtl().toMillis();
        if (expiresAt <= now) {
            return null;
        }
        session.setLastActiveAt(now);
        session.setExpiresAt(expiresAt);
        boolean updated = Boolean.TRUE.equals(stringRedisTemplate.opsForValue().setIfPresent(
                sessionKey(sessionId), JsonUtils.toJsonStr(session), Duration.ofMillis(expiresAt - now)));
        return updated ? session : null;
    }

    /**
     * 查询某个用户仍存在的会话；顺带清理索引里的过期 ID。
     *
     * @param userId 用户ID
     * @param currentSessionId 当前会话 ID
     * @return 管理端会话列表
     */
    public List<AdminSessionVO> list(Long userId, String currentSessionId) {
        return list(userId, currentSessionId, true);
    }

    /**
     * 查询某个用户仍存在的会话，按端区分索引。
     *
     * @param userId 用户ID
     * @param currentSessionId 当前会话 ID
     * @param admin true=管理端会话；false=门户端会话
     * @return 会话列表
     */
    public List<AdminSessionVO> list(Long userId, String currentSessionId, boolean admin) {
        var ids = stringRedisTemplate.opsForSet().members(userKey(userId, admin));
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }

        List<String> sessionIds = new ArrayList<>(ids);
        List<String> keys = sessionIds.stream().map(this::sessionKey).toList();
        List<String> values = stringRedisTemplate.opsForValue().multiGet(keys);
        if (values == null) {
            return List.of();
        }
        String revokedAt = stringRedisTemplate.opsForValue().get(ACCOUNT_SESSIONS_REVOKED_AT + userId);
        long cutoff = revokedAt == null ? 0 : Long.parseLong(revokedAt);

        List<AdminSessionVO> result = new ArrayList<>();
        for (int i = 0; i < sessionIds.size(); i++) {
            String sessionId = sessionIds.get(i);
            String json = i < values.size() ? values.get(i) : null;
            if (!StringUtils.hasText(json)) {
                stringRedisTemplate.opsForSet().remove(userKey(userId, admin), sessionId);
                continue;
            }
            try {
                AdminSession session = JsonUtils.toBean(json, AdminSession.class);
                // 原实现（hutool）：AdminSession session = JSONUtil.toBean(json, AdminSession.class);
                if (session.getCreatedAt() > cutoff && session.getExpiresAt() > System.currentTimeMillis()) {
                    result.add(toVO(session, sessionId.equals(currentSessionId)));
                }
            } catch (Exception e) {
                log.warn("管理端会话数据解析失败，sessionId={}", sessionId, e);
            }
        }
        result.sort(Comparator.comparing(AdminSessionVO::getLastActiveAt).reversed());
        return result;
    }

    /**
     * 撤销指定会话，并校验会话归属，防止跨用户删除。
     *
     * @param userId 用户ID
     * @param sessionId 会话标识
     * @return 本次条件判断的结果
     */
    public boolean revoke(Long userId, String sessionId) {
        AdminSession session = find(sessionId);
        if (session == null || !userId.equals(session.getUserId())) {
            return false;
        }
        remove(session);
        return true;
    }

    /**
     * 撤销当前用户除当前会话外的全部会话。
     *
     * @param userId 用户ID
     * @param currentSessionId 当前会话 ID
     * @return 成功撤销的会话数量
     */
    public int revokeOthers(Long userId, String currentSessionId) {
        return revokeOthers(userId, currentSessionId, true);
    }

    /**
     * 撤销当前用户除当前会话外的全部会话，按端区分索引。
     *
     * @param userId 用户ID
     * @param currentSessionId 当前会话 ID
     * @param admin true=管理端；false=门户端
     * @return 成功撤销的会话数量
     */
    public int revokeOthers(Long userId, String currentSessionId, boolean admin) {
        return revokeMatching(userId, sessionId -> !sessionId.equals(currentSessionId), admin);
    }

    /**
     * 撤销当前用户全部会话，包括当前会话。
     *
     * @param userId 用户ID
     * @return 成功撤销的会话数量
     */
    public int revokeAll(Long userId) {
        return revokeAll(userId, true);
    }

    /**
     * 撤销当前用户全部会话，按端区分索引。
     *
     * @param userId 用户ID
     * @param admin true=管理端；false=门户端
     * @return 成功撤销的会话数量
     */
    public int revokeAll(Long userId, boolean admin) {
        return revokeMatching(userId, ignored -> true, admin);
    }

    /**
     * 查找网页会话。
     *
     * @param sessionId 会话标识
     * @return 管理端会话
     */
    public AdminSession find(String sessionId) {
        if (!StringUtils.hasText(sessionId)) {
            return null;
        }
        String json = stringRedisTemplate.opsForValue().get(sessionKey(sessionId));
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return JsonUtils.toBean(json, AdminSession.class);
            // 原实现（hutool）：return JSONUtil.toBean(json, AdminSession.class);
        } catch (Exception e) {
            log.warn("管理端会话数据解析失败，sessionId={}", sessionId, e);
            return null;
        }
    }

    private int revokeMatching(Long userId, java.util.function.Predicate<String> predicate, boolean admin) {
        var ids = stringRedisTemplate.opsForSet().members(userKey(userId, admin));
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
                stringRedisTemplate.opsForSet().remove(userKey(userId, admin), sessionId);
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
        stringRedisTemplate.opsForSet().remove(userKey(session.getUserId(), true), session.getId());
        stringRedisTemplate.opsForSet().remove(userKey(session.getUserId(), false), session.getId());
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

    private String userKey(Long userId, boolean admin) {
        return (admin ? AUTH_ADMIN_USER_SESSION_KEY_PREFIX : AUTH_PORTAL_USER_SESSION_KEY_PREFIX) + userId;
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
