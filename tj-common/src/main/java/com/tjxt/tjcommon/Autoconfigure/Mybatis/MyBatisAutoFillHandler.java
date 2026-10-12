package com.tjxt.tjcommon.Autoconfigure.Mybatis;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.tjxt.tjcommon.Utils.UserContext;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

import static com.tjxt.tjcommon.Constants.Constant.DATA_FIELD_NAME_CREATER;
import static com.tjxt.tjcommon.Constants.Constant.DATA_FIELD_NAME_UPDATER;

/**
 * MyBatis-Plus 自动填充处理器。
 * <p>职责：在插入/更新操作时自动填充创建人、更新人及时间字段（从 UserContext 获取用户 ID）；
 * 仅当字段存在且值为 null 且用户 ID 不为 null 时才填。</p>
 * <p>使用：直接作为 Spring Bean 注入，MyBatis-Plus 自动拦截生效；仅支持单条记录操作。</p>
 * <p><b>前提：实体字段上必须写 {@code @TableField(fill = FieldFill.INSERT/UPDATE)}。</b></p>
 *
 * <h3>踩坑记录：实体上没有 fill 注解时，本类<b>一次都不会执行</b></h3>
 *
 * <p>MyBatis-Plus 3.5.x 的 {@code MybatisParameterHandler} 是这样开门的：</p>
 * <pre>
 * protected void insertFill(MetaObject metaObject, TableInfo tableInfo) {
 *     ... if (metaObjectHandler.openInsertFill() &amp;&amp; tableInfo.isWithInsertFill()) {
 *         metaObjectHandler.insertFill(metaObject);
 *     }
 * }
 * protected void updateFill(MetaObject metaObject, TableInfo tableInfo) {
 *     ... if (metaObjectHandler.openUpdateFill() &amp;&amp; tableInfo.isWithUpdateFill()) {
 *         metaObjectHandler.updateFill(metaObject);
 *     }
 * }
 * </pre>
 *
 * <p>而 {@code TableInfo.isWithInsertFill()/isWithUpdateFill()} 是<b>纯推导</b>出来的：
 * {@code TableInfo#setFieldList} 遍历所有字段，只要有一个 {@code TableFieldInfo} 的
 * {@code fieldFill} 是 {@code INSERT}/{@code INSERT_UPDATE}（插入）、
 * {@code UPDATE}/{@code INSERT_UPDATE}（更新），对应标志才置为 true；
 * 而 {@code fieldFill} 的唯一来源就是字段上的 {@code @TableField(fill = ...)}
 * （{@code TableFieldInfo} 里默认值是 {@code FieldFill.DEFAULT}）。</p>
 *
 * <p>所以：<b>没有注解 = 填充器永远不执行</b>。本类内部那些按字段名做的判断
 * （{@code metaObject.hasSetter("creater")}）是"门内"的逻辑——门都没开，写得再对也没用。
 * 反过来说，只要实体上有一个字段带了注解，本类就会被调用，届时它会把能填的字段
 * 一并填掉。</p>
 *
 * <p><b>★ 但"被调用"不等于"填得进去"——时间字段必须自己带注解</b>：
 * MP 的 {@code BaseStatementHandler} 先算好 INSERT 的 SQL 文本（动态 {@code <if>} 在这一刻求值），
 * 之后才构造 {@code MybatisParameterHandler}，而填充发生在后者的构造函数里 ——
 * <b>填充永远晚于 SQL 文本生成</b>。没有 fill 注解的字段会被包成
 * {@code <if test="createTime != null">}，而那一刻它还是 {@code null} ⇒ 该列根本不会出现在
 * INSERT 里，填充值也就永远落不了库（有 DB 默认值的表看不出来，因为它落的是默认值；
 * 没默认值的表直接 1364）。这条已由
 * {@code tj-common} 的 {@code MyBatisAutoFillInsertRoundTripTest} 用真实 INSERT 往返证实。</p>
 *
 * <p>结论：{@code createTime}/{@code updateTime} 若要由本类写入，<b>同样需要</b>
 * {@code @TableField(fill = FieldFill.INSERT / INSERT_UPDATE)}；全库只有
 * {@code course_teacher} 的这两列没有 DEFAULT，所以只有它非加不可（见该实体的注释）。</p>
 *
 * <p><b>后果</b>：{@code db/schema.sql} 里有一批表的 {@code creater/updater} 是
 * {@code bigint NOT NULL} 且<b>没有</b> {@code DEFAULT}（course、course_content、
 * course_teacher、subject、message_template、notice_task、notice_template、
 * sms_third_platform、pay_channel、order、order_detail、refund_apply）。
 * MyBatis-Plus 默认的 {@code FieldStrategy.NOT_NULL} 会把值为 null 的列从 INSERT 里省掉，
 * MySQL 严格模式下立刻报 {@code 1364 Field 'creater' doesn't have a default value}，
 * 接口直接 500。填充器没执行时，连 {@code create_time/update_time} 都一起丢
 * （{@code course_teacher} 这两列也没有默认值）。</p>
 *
 * <p><b>因此新增实体时必须遵守</b>：只要表里有 {@code creater/updater} 列，
 * 就给 {@code creater} 加 {@code @TableField(fill = FieldFill.INSERT)}、
 * 给 {@code updater} 加 {@code @TableField(fill = FieldFill.INSERT_UPDATE)}，
 * 即使代码里已经手工 {@code setCreater(...)} 也要加（手工只覆盖那一列，
 * 而且更新时仍然需要 {@code updater}）。回归测试见各业务模块的
 * {@code MyBatisAutoFillRegistrationTest}——它断言危险实体的
 * {@code isWithInsertFill()/isWithUpdateFill()} 必须为 true，
 * 少注解会直接测试失败，而不是等到线上插入报 1364。</p>
 */
@Slf4j
@Component
public class MyBatisAutoFillHandler implements MetaObjectHandler {

    @Override
    public void insertFill(MetaObject metaObject) {
        // 1. 获取当前用户 ID（可能为 null，表示未登录）
        Long userId = UserContext.getUser();
        // 2. 自动填充创建人（如果实体类有该字段且未设置）
        if (metaObject.hasSetter(DATA_FIELD_NAME_CREATER)) {
            Object createVal = getFieldValByName(DATA_FIELD_NAME_CREATER, metaObject);
            if (createVal == null && userId != null) setFieldValByName(DATA_FIELD_NAME_CREATER, userId, metaObject);
        }
        // 3. 自动填充更新时间（可选）
        if (metaObject.hasSetter("createTime")) setFieldValByName("createTime", LocalDateTime.now(), metaObject);
        // 4. 更新人字段在插入时也可以同步填充（视业务需要）
        updateFill(metaObject);
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        Long userId = UserContext.getUser();
        if (metaObject.hasSetter(DATA_FIELD_NAME_UPDATER) && userId != null) {
            Object updateVal = getFieldValByName(DATA_FIELD_NAME_UPDATER, metaObject);
            if (updateVal == null) setFieldValByName(DATA_FIELD_NAME_UPDATER, userId, metaObject);
        }
        // 填充更新时间
        if (metaObject.hasSetter("updateTime")) {
            setFieldValByName("updateTime", LocalDateTime.now(), metaObject);
        }
    }
}
