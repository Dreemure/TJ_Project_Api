package com.tjxt.tjcourse;

import com.tjxt.tjcommon.Cqrs.CommandService;
import com.tjxt.tjcommon.Cqrs.QueryService;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.SimpleMetadataReaderFactory;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CQRS 约定的编译期外保障。
 *
 * <p>为什么需要这个测试：约定只写在文档里，半年后一定会有人把查询写回写服务、
 * 或者让只读服务依赖写服务——这些都不会编译报错，只会让"轻量 CQRS"慢慢名存实亡。
 * 这里用反射把约定变成会失败的断言。</p>
 */
class CqrsConventionTest {

    private static final String SERVICE_PKG = "com.tjxt.tjcourse.Service";

    @Test
    void commandAndQueryInterfacesMustExtendMarkers() throws Exception {
        for (Class<?> type : scan(SERVICE_PKG)) {
            if (!type.isInterface()) {
                continue;
            }
            String name = type.getSimpleName();
            if (name.endsWith("CommandService")) {
                assertTrue(CommandService.class.isAssignableFrom(type),
                        type.getName() + " 是命令接口，必须 extends CommandService");
            }
            if (name.endsWith("QueryService")) {
                assertTrue(QueryService.class.isAssignableFrom(type),
                        type.getName() + " 是查询接口，必须 extends QueryService");
            }
        }
    }

    @Test
    void queryImplementationsMustBeReadOnlyAndNotDependOnCommands() throws Exception {
        List<Class<?>> impls = scan(SERVICE_PKG + ".Impl").stream()
                .filter(c -> c.getSimpleName().endsWith("QueryServiceImpl"))
                .toList();
        assertFalse(impls.isEmpty(), "没有找到任何 *QueryServiceImpl，约定测试本身失效了");

        for (Class<?> impl : impls) {
            assertTrue(QueryService.class.isAssignableFrom(impl),
                    impl.getName() + " 必须实现 QueryService");
            assertTrue(hasReadOnlyTransactional(impl),
                    impl.getName() + " 至少要在类或方法上标注 @Transactional(readOnly = true)");

            for (Field field : impl.getDeclaredFields()) {
                assertFalse(CommandService.class.isAssignableFrom(field.getType()),
                        impl.getName() + " 的字段 " + field.getName() + " 是命令服务：查询侧不得依赖写侧");
            }
            for (var ctor : impl.getConstructors()) {
                for (Class<?> param : ctor.getParameterTypes()) {
                    assertFalse(CommandService.class.isAssignableFrom(param),
                            impl.getName() + " 的构造器参数 " + param.getName() + " 是命令服务：查询侧不得依赖写侧");
                }
            }
        }
    }

    private static boolean hasReadOnlyTransactional(Class<?> type) {
        Transactional onClass = type.getAnnotation(Transactional.class);
        if (onClass != null && onClass.readOnly()) {
            return true;
        }
        for (var method : type.getMethods()) {
            Transactional onMethod = method.getAnnotation(Transactional.class);
            if (onMethod != null && onMethod.readOnly()) {
                return true;
            }
        }
        return false;
    }

    /** 按包扫描 classpath 下的具体类（不依赖 Spring 容器，也不加载注解上下文）。 */
    private static List<Class<?>> scan(String pkg) throws Exception {
        var resolver = new PathMatchingResourcePatternResolver();
        var readerFactory = new SimpleMetadataReaderFactory();
        List<Class<?>> classes = new ArrayList<>();
        for (Resource resource : resolver.getResources("classpath*:" + pkg.replace('.', '/') + "/**/*.class")) {
            MetadataReader reader = readerFactory.getMetadataReader(resource);
            String className = reader.getClassMetadata().getClassName();
            if (className.contains("$")) {
                continue;
            }
            classes.add(Class.forName(className));
        }
        return classes;
    }
}
