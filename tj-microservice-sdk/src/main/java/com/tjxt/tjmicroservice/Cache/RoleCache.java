package com.tjxt.tjmicroservice.Cache;

import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjmicroservice.Client.AuthGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Auth.RoleDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.github.benmanes.caffeine.cache.Cache;
import lombok.RequiredArgsConstructor;

/**
 * 角色缓存管理。
 * 职责：基于 Caffeine 缓存角色数据（key=角色id），提供角色名称查询与员工名称拼接能力。
 * 数据来源：通过 AuthGrpcClient 调用认证服务获取角色，懒加载进缓存。
 * 注意：
 *   - 本类不是组件（没有 @Component）：Bean 由 RoleCacheConfig 统一注册，避免与 @Bean 定义重复
 *   - 角色数据变更时需通过 roleCaches.invalidate(roleId) 主动失效。
 */
@RequiredArgsConstructor
public class RoleCache {

    private final Cache<Long, RoleDTO> roleCaches;
    private final AuthGrpcClient authGrpcClient;

    /**
     * 根据角色id查询角色名称。
     *
     * @param roleId 角色id
     * @return 角色名称；不存在时返回 null
     */
    public String getRoleName(Long roleId) {
        if (roleId == null) {
            return null;
        }
        // ⚠️ 不能用 roleCaches.get(roleId, mappingFunction)：Caffeine 的该方法**不允许映射函数返回 null**
        // （会直接抛 NullPointerException）。而 queryRoleById 在"调用失败/角色不存在"时正是返回 null，
        // 所以这里手工处理 miss，把 null 挡在缓存之外。
        RoleDTO role = roleCaches.getIfPresent(roleId);
        if (role == null) {
            role = authGrpcClient.queryRoleById(roleId);
            if (role == null) {
                return null;
            }
            roleCaches.put(roleId, role);
        }
        return role.getName();
    }

    /**
     * 拼接用户显示名称。
     * <p>学生直接返回用户名；员工返回"角色名-用户名"格式。
     *
     * @param u 用户信息
     * @return 显示名称；用户为 null 时返回 "--"
     */
    public String exchangeRoleName(UserDTO u) {
        if (u == null) return "--";
        if (UserType.STUDENT.equalsValue(u.getType())) {
            // 学生，直接返回角色名称
            return u.getName();
        } else {
            // 管理员需要拼接角色名称；角色查不到时不要把显示名拼成 "null-张三"
            String roleName = getRoleName(u.getRoleId());
            return (roleName == null || roleName.isBlank()) ? u.getName() : roleName + "-" + u.getName();
        }
    }
}
