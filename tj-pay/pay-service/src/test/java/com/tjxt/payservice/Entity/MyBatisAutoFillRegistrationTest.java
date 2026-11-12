package com.tjxt.payservice.Entity;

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

    @Test
    @DisplayName("pay 模块带审计列的三个实体都带了 fill 注解，MP 的填充门是开着的")
    void entitiesWithAuditColumnsMustRegisterAutoFill() {
        assertAuditFieldsRegistered(PayChannel.class,
                "本表（pay_channel）的 creater/updater 是 bigint NOT NULL 且没有 DEFAULT，"
                        + "新增支付渠道会报 1364 Field 'creater' doesn't have a default value，接口直接 500");
        assertAuditFieldsRegistered(PayOrder.class,
                "本表（pay_order）的 creater/updater 是 bigint NOT NULL DEFAULT '0'，"
                        + "插入不报错，但支付单的审计列会<b>静默落成 0</b>，"
                        + "事后查不出这张支付单是谁建的、谁改的");
        assertAuditFieldsRegistered(RefundOrder.class,
                "本表（refund_order）的 creater/updater 是 bigint NOT NULL DEFAULT '0'，"
                        + "插入不报错，但退款单的审计列会<b>静默落成 0</b>，"
                        + "手工对账补的单据查不出是谁操作的");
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
     * <p>为什么 pay-service 需要自己造一个：本模块三个实体的注解都在位，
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
