package com.tjxt.tjuser.Controller;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用户查询类接口的授权护栏。
 * <p>{@code /list} 允许匿名访问，但只返回脱敏名片；按 id、手机号取资料的接口必须持 {@code user:view} 权限码，
 * 增改用户必须持 {@code user:manage}。原先的 {@code hasRole('STAFF')} 已在 2026-12-13 迁移为权限码，
 * 放行范围保持不变（员工角色 1/4/5/6/7 均被授码）。</p>
 */
class UserControllerAccessTest {

    @Test
    void sensitiveQueriesRequireUserView() {
        assertCode("queryUserById", "hasAuthority('user:view')");
        assertCode("queryUserType", "hasAuthority('user:view')");
        assertCode("exchangeUserIdWithPhone", "hasAuthority('user:view')");
    }

    @Test
    void userWritesRequireUserManage() {
        assertCode("saveUser", "hasAuthority('user:manage')");
        assertCode("updateUser", "hasAuthority('user:manage')");
    }

    @Test
    void listIsPublicButNotStaffOnly() {
        assertThat(findMethod("queryUserByIds").getAnnotation(PreAuthorize.class))
                .as("UserController#queryUserByIds 允许匿名访问（内部按角色脱敏）")
                .isNull();
    }

    private static void assertCode(String methodName, String expected) {
        PreAuthorize annotation = findMethod(methodName).getAnnotation(PreAuthorize.class);
        assertThat(annotation)
                .as("UserController#%s 必须标注 @PreAuthorize", methodName)
                .isNotNull();
        assertThat(annotation.value())
                .as("UserController#%s 的权限表达式", methodName)
                .isEqualTo(expected);
    }

    private static Method findMethod(String methodName) {
        return java.util.Arrays.stream(UserController.class.getDeclaredMethods())
                .filter(method -> method.getName().equals(methodName))
                .filter(method -> !Modifier.isPrivate(method.getModifiers()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("UserController 缺少方法 " + methodName));
    }
}
