package com.tjxt.tjmedia.Controller;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 媒资删除接口的授权护栏。
 * <p>删除只要求登录，归属校验在服务层的 FileAccessGuard（员工可删全部，其他人只能删自己的）；
 * 测试防止后续重构把注解删掉、把未登录请求放进来。</p>
 */
class MediaControllerAccessTest {

    @Test
    void deleteEndpointsRequireLogin() {
        assertAuthenticated(MediaController.class, "deleteMedia");
        assertAuthenticated(MediaController.class, "deleteMedias");
        assertAuthenticated(FileController.class, "deleteFileById");
    }

    private static void assertAuthenticated(Class<?> controller, String methodName) {
        PreAuthorize annotation = findMethod(controller, methodName).getAnnotation(PreAuthorize.class);
        assertThat(annotation)
                .as("%s#%s 必须标注 @PreAuthorize", controller.getSimpleName(), methodName)
                .isNotNull();
        assertThat(annotation.value())
                .as("%s#%s 的权限表达式", controller.getSimpleName(), methodName)
                .isEqualTo("isAuthenticated()");
    }

    private static Method findMethod(Class<?> controller, String methodName) {
        return Arrays.stream(controller.getDeclaredMethods())
                .filter(method -> method.getName().equals(methodName))
                .filter(method -> !Modifier.isPrivate(method.getModifiers()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(controller.getSimpleName() + " 缺少方法 " + methodName));
    }
}
