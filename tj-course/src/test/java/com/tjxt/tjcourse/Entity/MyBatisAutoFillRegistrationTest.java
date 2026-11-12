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
 * 验证本模块实体的 fill 注解能触发 MyBatis-Plus 审计字段填充。
 * <p>仅初始化实体元数据，不连接数据库；真实 INSERT 往返由 tj-common 的相关测试覆盖。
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
