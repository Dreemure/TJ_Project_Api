package com.tjxt.tjuser.Constants;

import java.time.Duration;

/**
 * 用户服务的业务常量。
 * <p>职责：集中管理默认密码、老师/学生的固定角色id，以及短信验证码在 Redis 中的 key 前缀与有效期。</p>
 * <p>为什么老师和学生的角色id写死在这里：这两类角色是业务上固定的（对应
 * {@code UserType.TEACHER}/{@code UserType.STUDENT}），登录时不必远程查 auth 服务；
 * 只有"员工"（STAFF）的角色是可配置的，需要按 role_id 查 user_detail。</p>
 */
public interface UserConstants {

    /** 新增用户（员工/老师）以及重置密码时使用的默认密码 */
    String DEFAULT_PASSWORD = "123456";

    long INITIAL_ADMIN_ID = 1L;
    String DEMO_ADMIN_PASSWORD = "admin";

    /** 学生角色id（与 auth 服务 tj_auth.role 中的记录对应） */
    Long STUDENT_ROLE_ID = 2L;
    /** 学生角色名称，用于 myInfo 直接给出角色名，省一次远程调用 */
    String STUDENT_ROLE_NAME = "学生";

    /** 教师角色id */
    Long TEACHER_ROLE_ID = 3L;
    /** 教师角色名称 */
    String TEACHER_ROLE_NAME = "教师";

    /** 验证码的 Redis key 前缀，完整 key = 前缀 + 手机号 */
    String USER_VERIFY_CODE_KEY = "sms:user:code:phone:";
    /** 验证码有效期，5分钟 */
    Duration USER_VERIFY_CODE_TTL = Duration.ofMinutes(5);

    /**
     * 用户公开资料的缓存 key。
     *
     * @param userId 用户ID
     * @return 生成或查询得到的用户profile文本
     */
    static String userProfile(Long userId) {
        return "user:profile:" + userId;
    }

    /**
     * 当前用户完整信息页的缓存 key。
     *
     * @param userId 用户ID
     * @return 生成或查询得到的当前用户信息文本
     */
    static String myInfo(Long userId) {
        return "user:my-info:" + userId;
    }
}
