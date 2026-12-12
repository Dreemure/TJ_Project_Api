package com.tjxt.tjuser.Controller;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 用户查询类接口的授权护栏。
 * <p>{@code /list} 允许匿名访问，但只返回脱敏名片；按 id、手机号取资料的接口必须保持员工（STAFF）才能访问。</p>
 */
class UserControllerAccessTest {

    @Test
    void sensitiveQueriesRequireStaff() {
        assertStaff("queryUserById");
        assertStaff("queryUserType");
        assertStaff("exchangeUserIdWithPhone");
    }

    @Test
    void listIsPublicButNotStaffOnly() {
        assertThat(findMethod("queryUserByIds").getAnnotation(PreAuthorize.class))
                .as("UserController#queryUserByIds 允许匿名访问（内部按角色脱敏）")
                .isNull();
    }

    private static void assertStaff(String methodName) {
        PreAuthorize annotation = findMethod(methodName).getAnnotation(PreAuthorize.class);
        assertThat(annotation)
                .as("UserController#%s 必须标注 @PreAuthorize", methodName)
                .isNotNull();
        assertThat(annotation.value())
                .as("UserController#%s 的权限表达式", methodName)
                .isEqualTo("hasRole('STAFF')");
    }

    private static Method findMethod(String methodName) {
        return java.util.Arrays.stream(UserController.class.getDeclaredMethods())
                .filter(method -> method.getName().equals(methodName))
                .filter(method -> !Modifier.isPrivate(method.getModifiers()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("UserController 缺少方法 " + methodName));
    }
}
