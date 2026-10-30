package com.tjxt.tjcourse.Entity;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 审计字段自动填充的「注册」回归测试：断言危险实体上确实有能让 MP 调用
 * {@code MyBatisAutoFillHandler} 的 {@code @TableField(fill = ...)}。
 *
 * <p><b>为什么需要这个测试</b>：MyBatis-Plus 3.5.x 的 {@code MybatisParameterHandler} 只在
 * {@code TableInfo.isWithInsertFill()/isWithUpdateFill()} 为 true 时才调用
 * {@code MetaObjectHandler}，而这个标志<b>完全由字段上的 {@code @TableField(fill = ...)} 推导</b>
 * （见 {@code TableInfo#setFieldList} / {@code TableFieldInfo}）。所以"忘了写注解"这种看起来
 * 只影响文档的疏忽，真实后果分两档，tj-course 里<b>两档都有</b>：</p>
 * <ul>
 *   <li>{@link Course}/{@link CourseContent}/{@link CourseTeacher}/{@link Subject}：
 *       {@code creater/updater} 是 {@code bigint NOT NULL} 且<b>没有</b> {@code DEFAULT}，
 *       漏注解 → 填充器不执行 → MP 默认的 {@code FieldStrategy.NOT_NULL} 把 null 列从 INSERT
 *       里省掉 → MySQL 严格模式报 {@code 1364 Field 'creater' doesn't have a default value} → 接口 500；</li>
 *   <li>{@link Category}/{@link CourseCatalogue}/{@link CourseCatalogueDraft}/
 *       {@link CourseContentDraft}/{@link CourseDraft}/{@link CourseTeacherDraft}：
 *       {@code creater/updater} 是 {@code bigint NOT NULL DEFAULT '0'}，漏注解<b>不报错</b>，
 *       代价是审计列<b>静默落成 0</b>——分类、目录、课程草稿"谁建的、谁改的"彻底丢失。
 *       这一档更危险：没有异常、没有日志，只有事后追责时才发现查不出操作人。</li>
 * </ul>
 *
 * <p><b>覆盖面</b>：本测试只能看到 tj-course 模块自己的实体（测试类路径不跨模块，
 * 也刻意不去改 pom 加依赖）。本模块带 {@code creater/updater} 的实体共 10 个，全部覆盖。
 * 其它模块由各自模块的 {@code MyBatisAutoFillRegistrationTest} 覆盖：message-service（4 个）、
 * tj-trade（3 个）、pay-service（3 个）、tj-auth（3 个）、tj-media（2 个）、
 * tj-exam（1 个）、tj-user（2 个）、tj-promotion（1 个）。</p>
 *
 * <p><b>为什么不用 Spring 容器</b>：{@code TableInfoHelper.initTableInfo} 是纯反射的元数据初始化，
 * 不连库、不起容器，{@code mvn test} 秒级可跑。同一个 JVM 里对同一个类重复调用是安全的：
 * {@code initTableInfo} 命中 {@code TABLE_INFO_CACHE} 后会直接返回缓存，缓存里的标志也是
 * 首次初始化时按注解算好的；若传入的 {@code Configuration} 与缓存里的不是同一个实例，
 * 它会用新配置重新初始化并重算标志，不会把旧结果串给新配置。</p>
 */
class MyBatisAutoFillRegistrationTest {

    /** 一个测试类共用一个 Configuration，保证多次 initTableInfo 走的是同一套元数据环境。 */
    private static final MybatisConfiguration CONFIGURATION = new MybatisConfiguration();
    private static final MapperBuilderAssistant ASSISTANT = new MapperBuilderAssistant(CONFIGURATION, "");

    /** 失败提示里统一给出的修法，避免后来人只知道报错不知道怎么办。 */
    private static final String FIX_HINT =
            " 修法：creater 加 @TableField(fill = FieldFill.INSERT)，"
                    + "updater 加 @TableField(fill = FieldFill.INSERT_UPDATE)（参考 PayChannel）。";

    /** 第一档后果：NOT NULL 且无默认值 → 直接 1364。 */
    private static final String CONSEQUENCE_1364 =
            "本表的 creater/updater 是 bigint NOT NULL 且没有 DEFAULT，"
                    + "插入会报 1364 Field 'creater' doesn't have a default value，接口直接 500";

    /** 第二档后果：NOT NULL DEFAULT '0' → 不报错但审计列静默落 0。 */
    private static final String CONSEQUENCE_SILENT_ZERO =
            "本表的 creater/updater 是 bigint NOT NULL DEFAULT '0'，插入不报错，"
                    + "但审计列会<b>静默落成 0</b>，事后查不出这行数据是谁建的、谁改的";

    @Test
    @DisplayName("course 模块的危险实体都带了 fill 注解，MP 的填充门是开着的")
    void dangerousEntitiesMustRegisterAutoFill() {
        assertAuditFieldsRegistered(Course.class, CONSEQUENCE_1364);
        assertAuditFieldsRegistered(CourseContent.class, CONSEQUENCE_1364);
        assertAuditFieldsRegistered(CourseTeacher.class, CONSEQUENCE_1364);
        assertAuditFieldsRegistered(Subject.class, CONSEQUENCE_1364);
    }

    @Test
    @DisplayName("course 模块「审计列有默认值」的实体也都带了 fill 注解，审计信息不会静默变 0")
    void entitiesWithDefaultedAuditColumnsMustRegisterAutoFill() {
        assertAuditFieldsRegistered(Category.class, CONSEQUENCE_SILENT_ZERO);
        assertAuditFieldsRegistered(CourseCatalogue.class, CONSEQUENCE_SILENT_ZERO);
        assertAuditFieldsRegistered(CourseCatalogueDraft.class, CONSEQUENCE_SILENT_ZERO);
        assertAuditFieldsRegistered(CourseContentDraft.class, CONSEQUENCE_SILENT_ZERO);
        assertAuditFieldsRegistered(CourseDraft.class, CONSEQUENCE_SILENT_ZERO);
        assertAuditFieldsRegistered(CourseTeacherDraft.class, CONSEQUENCE_SILENT_ZERO);
    }

    @Test
    @DisplayName("反例：course_subject 没有审计列，两个标志必须都是 false（标志是按注解推导的，不是恒真）")
    void entityWithoutAuditColumnsMustNotRegisterAutoFill() {
        TableInfo info = TableInfoHelper.initTableInfo(ASSISTANT, CourseSubject.class);
        assertFalse(info.isWithInsertFill(),
                "CourseSubject 一个 fill 注解都没有，isWithInsertFill() 必须是 false："
                        + "这条反例证明该标志确实由 @TableField(fill = ...) 推导，而不是恒真。");
        assertFalse(info.isWithUpdateFill(),
                "CourseSubject 同理，isWithUpdateFill() 必须是 false。");
    }

    /**
     * 断言实体的 {@code creater/updater} 上确实带了可触发填充器的注解。
     *
     * @param entity       待检查实体（其表必须有 creater/updater 列）
     * @param consequence  该表漏注解的具体后果，拼进失败信息里，避免只报一句"没填充"
     */
    private static void assertAuditFieldsRegistered(Class<?> entity, String consequence) {
        TableInfo info = TableInfoHelper.initTableInfo(ASSISTANT, entity);

        assertTrue(info.isWithInsertFill(),
                entity.getName() + " 的字段上没有任何 @TableField(fill = FieldFill.INSERT/INSERT_UPDATE)："
                        + "MP 3.5.x 只在 TableInfo.isWithInsertFill() 为 true 时才调用 "
                        + "MyBatisAutoFillHandler.insertFill，没有注解填充器一次都不执行；"
                        + consequence + "。" + FIX_HINT);
        assertTrue(info.isWithUpdateFill(),
                entity.getName() + " 的字段上没有任何 @TableField(fill = FieldFill.UPDATE/INSERT_UPDATE)："
                        + "更新时 MP 的 updateFill 同样不会执行，updater/updateTime 不会被维护；"
                        + consequence + "。" + FIX_HINT);

        assertFieldFill(info, entity, "creater", true, false, consequence);
        // 注意：FieldFill.INSERT_UPDATE 同时点亮 withInsertFill 与 withUpdateFill
        //（TableFieldInfo：INSERT_UPDATE 两边的判断都命中），所以 updater 这里两个期望都是 true；
        // 真正与 creater 区分开的是 withUpdateFill——creater 必须是 false（只允许 INSERT）。
        assertFieldFill(info, entity, "updater", true, true, consequence);
    }

    /**
     * 逐个字段断言：{@code creater} 必须只触发 INSERT、{@code updater} 必须 INSERT/UPDATE 都能触发。
     * 分字段断言是为了让失败信息直接指出"谁少了注解"，而不是只报一句"整个实体没填充"。
     */
    private static void assertFieldFill(TableInfo info, Class<?> entity, String property,
                                        boolean expectInsertFill, boolean expectUpdateFill,
                                        String consequence) {
        Optional<TableFieldInfo> found = info.getFieldList().stream()
                .filter(f -> property.equals(f.getProperty()))
                .findFirst();
        assertTrue(found.isPresent(),
                entity.getSimpleName() + " 上已经没有 " + property + " 字段了？"
                        + "如果是重构删掉了审计列，请同步调整本测试的覆盖面。");

        TableFieldInfo field = found.get();
        assertEquals(expectInsertFill, field.isWithInsertFill(),
                entity.getSimpleName() + "." + property + " 少了 @TableField(fill = ...)，"
                        + "withInsertFill 不是预期的 " + expectInsertFill
                        + "（实际 " + field.isWithInsertFill() + "）；" + consequence + "。" + FIX_HINT);
        assertEquals(expectUpdateFill, field.isWithUpdateFill(),
                entity.getSimpleName() + "." + property + " 少了 @TableField(fill = ...)，"
                        + "withUpdateFill 不是预期的 " + expectUpdateFill
                        + "（实际 " + field.isWithUpdateFill() + "）；" + consequence + "。" + FIX_HINT);
    }
}
