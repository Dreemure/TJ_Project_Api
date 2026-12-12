package com.tjxt.tjmedia.Controller;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 媒资删除接口的授权护栏。
 * <p>file 表没有上传者字段，删除无法按归属校验，只能限定为员工（STAFF）；测试防止后续重构把注解删掉。</p>
 */
class MediaControllerAccessTest {

    @Test
    void deleteEndpointsRequireStaff() {
        assertStaff(MediaController.class, "deleteMedia");
        assertStaff(MediaController.class, "deleteMedias");
        assertStaff(FileController.class, "deleteFileById");
    }

    private static void assertStaff(Class<?> controller, String methodName) {
        PreAuthorize annotation = findMethod(controller, methodName).getAnnotation(PreAuthorize.class);
        assertThat(annotation)
                .as("%s#%s 必须标注 @PreAuthorize", controller.getSimpleName(), methodName)
                .isNotNull();
        assertThat(annotation.value())
                .as("%s#%s 的权限表达式", controller.getSimpleName(), methodName)
                .isEqualTo("hasRole('STAFF')");
    }

    private static Method findMethod(Class<?> controller, String methodName) {
        return Arrays.stream(controller.getDeclaredMethods())
                .filter(method -> method.getName().equals(methodName))
                .filter(method -> !Modifier.isPrivate(method.getModifiers()))
                .findFirst()
                .orElseThrow(() -> new AssertionError(controller.getSimpleName() + " 缺少方法 " + methodName));
    }
}
