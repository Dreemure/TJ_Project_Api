package com.tjxt.tjuser.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableFieldInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfo;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 审计字段自动填充的「注册」回归测试：断言 {@link User} 与 {@link UserDetail} 上确实有
 * 能让 MP 调用 {@code MyBatisAutoFillHandler} 的 {@code @TableField(fill = ...)}。
 *
 * <p><b>为什么专门盯住这两个实体</b>：MyBatis-Plus 3.5.x 的 {@code MybatisParameterHandler}
 * 只在 {@code TableInfo.isWithInsertFill()/isWithUpdateFill()} 为 true 时才调用
 * {@code MetaObjectHandler}，而这个标志<b>完全由字段上的 {@code @TableField(fill = ...)} 推导</b>。
 * {@code tj_user.user} 与 {@code tj_user.user_detail} 的审计列在 {@code db/schema.sql} 里是
 * {@code creater bigint DEFAULT NULL} + {@code updater bigint DEFAULT '0'}
 * （第 2531-2532、2599-2600 行）：漏注解<b>不报 1364</b>，代价是审计列<b>静默取默认值</b>
 * （NULL / 0）——"谁拉进来的这个学员/老师、谁把他的账号停用的"完全查不出来。
 * 这一档比 1364 更隐蔽：没有异常、没有日志，只有事后追责时才发现。</p>
 *
 * <p><b>覆盖面</b>：本测试只能看到 tj-user 自己的实体（测试类路径不跨模块，
 * 也刻意不去改 pom 加依赖）。本模块的实体只有这两个，且都带 {@code creater/updater}
 * （{@code user} 表还有 {@code dep_id} 等列），所以反例只能用下面那个<b>故意</b>造的裸实体。
 * 其它模块由各自的 {@code MyBatisAutoFillRegistrationTest} 覆盖：tj-course（10 个）、
 * message-service（4 个）、tj-trade（3 个）、pay-service（3 个）、tj-auth（3 个）、
 * tj-media（2 个）、tj-exam（1 个）、tj-promotion（1 个）。</p>
 *
 * <p><b>为什么不用 Spring 容器</b>：{@code TableInfoHelper.initTableInfo} 是纯反射的元数据初始化，
 * 不连库、不起容器（因此也不会去连 Nacos/Redis），{@code mvn test} 秒级可跑。
 * 同一个 JVM 里对同一个类重复调用是安全的：{@code initTableInfo} 命中
 * {@code TABLE_INFO_CACHE} 后会直接返回缓存，缓存里的标志也是首次初始化时按注解算好的；
 * 若传入的 {@code Configuration} 与缓存里的不是同一个实例，它会用新配置重新初始化并重算标志。</p>
 */
class MyBatisAutoFillRegistrationTest {

    /** 一个测试类共用一个 Configuration，保证多次 initTableInfo 走的是同一套元数据环境。 */
    private static final MybatisConfiguration CONFIGURATION = new MybatisConfiguration();
    private static final MapperBuilderAssistant ASSISTANT = new MapperBuilderAssistant(CONFIGURATION, "");

    /** 失败提示里统一给出的修法，避免后来人只知道报错不知道怎么办。 */
    private static final String FIX_HINT =
            " 修法：creater 加 @TableField(fill = FieldFill.INSERT)，"
                    + "updater 加 @TableField(fill = FieldFill.INSERT_UPDATE)（参考 PayChannel）。";

    /** 本模块两张表的共同后果：creater 可空、updater DEFAULT '0' → 不报错但审计列静默取默认值。 */
    private static final String CONSEQUENCE_SILENT_DEFAULT =
            "本表的 creater 是 bigint DEFAULT NULL、updater 是 bigint DEFAULT '0'，插入不报错，"
                    + "但审计列会<b>静默取默认值</b>（NULL / 0），"
                    + "事后查不出这个账号是谁创建的、谁改过（停用/改密/换角色）";

    @Test
    @DisplayName("user 模块带审计列的实体都带了 fill 注解，审计信息不会静默取默认值")
    void entitiesWithAuditColumnsMustRegisterAutoFill() {
        assertAuditFieldsRegistered(User.class, CONSEQUENCE_SILENT_DEFAULT);
        assertAuditFieldsRegistered(UserDetail.class, CONSEQUENCE_SILENT_DEFAULT);
    }

    @Test
    @DisplayName("反例：一个只有 creater/updater 字段、没有任何 fill 注解的实体，两个标志必须是 false")
    void entityWithoutFillAnnotationMustNotRegisterAutoFill() {
        TableInfo info = TableInfoHelper.initTableInfo(ASSISTANT, EntityWithoutFillAnnotation.class);
        assertFalse(info.isWithInsertFill(),
                "EntityWithoutFillAnnotation 有 creater/updater 字段但一个 fill 注解都没有，"
                        + "isWithInsertFill() 必须是 false：这条反例证明该标志确实由 "
                        + "@TableField(fill = ...) 推导，而不是「有 creater 字段就为 true」。");
        assertFalse(info.isWithUpdateFill(),
                "EntityWithoutFillAnnotation 同理，isWithUpdateFill() 必须是 false。");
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

    /**
     * 反例用的"裸实体"：<b>故意</b>只声明 creater/updater 字段而不写任何 fill 注解，
     * 也不对应任何真实表。
     *
     * <p>为什么 tj-user 需要自己造一个：本模块只有 User/UserDetail 两个实体，注解都在位，
     * 拿不出天然反例；而"有 creater/updater 字段却没有注解 → 标志为 false"
     * 恰好就是本次系统性 bug 的成因，值得单独钉一条。</p>
     */
    @TableName("probe_entity_without_fill_annotation")
    static class EntityWithoutFillAnnotation {

        @TableId(value = "id", type = IdType.AUTO)
        private Long id;

        @TableField
        private Long creater;

        @TableField
        private Long updater;

        @TableField
        private LocalDateTime createTime;
    }
}
