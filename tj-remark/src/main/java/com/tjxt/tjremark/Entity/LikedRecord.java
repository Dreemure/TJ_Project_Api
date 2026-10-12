package com.tjxt.tjremark.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 点赞记录表
 * </p>
 *
 * <p><b>表结构依据</b>：{@code db/schema.sql} 的 {@code tj_remark.liked_record}
 * （第 2826 行）：{@code id / user_id / biz_id / biz_type / create_time / update_time}。
 * 列名与属性名交给 MyBatis-Plus 的驼峰映射处理，不额外写 {@code @TableField("user_id")}。</p>
 *
 * @author 虎哥
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("liked_record")
public class LikedRecord implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键id
     *
     * <p><b>为什么是 {@link IdType#AUTO} 而不是 {@code ASSIGN_ID}</b>：schema 里这一列是
     * {@code bigint NOT NULL AUTO_INCREMENT}，自增值由数据库给。若改成雪花ID，这条 INSERT
     * 会自己带 id，自增列虽然仍能写入，但和 schema 的意图不一致；而 tj-user 的 {@code user} 表
     * 没有 AUTO_INCREMENT，才必须用 ASSIGN_ID —— 两张表的策略不同是**表结构决定的**，
     * 不能照抄。老项目此处也是 {@code IdType.AUTO}。</p>
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 用户id
     */
    @TableField
    private Long userId;

    /**
     * 点赞的业务id
     */
    @TableField
    private Long bizId;

    /**
     * 点赞的业务类型（取值见 SDK 的 {@code com.tjxt.tjmicroservice.Constants.LikeBizType}：
     * 目前是 {@code QA} / {@code NOTE}；见 schema 的 varchar(32)）
     */
    @TableField
    private String bizType;

    /**
     * 创建时间
     *
     * <p><b>为什么没有 {@code @TableField(fill = FieldFill.INSERT)}</b>：本表
     * （{@code tj_remark.liked_record}）<b>没有</b> {@code creater/updater} 审计列，
     * 时间列又有 {@code DEFAULT CURRENT_TIMESTAMP} 兜底，所以这里不需要注解。</p>
     *
     * <p><b>但不要从这里得出"tj-common 的填充器不需要注解"的结论</b>：MyBatis-Plus 3.5.x
     * 只在实体存在 {@code @TableField(fill = ...)} 时才会调用 {@code MetaObjectHandler}
     * （门是 {@code TableInfo.isWithInsertFill()/isWithUpdateFill()}，由注解推导）。
     * 也就是说没有注解时填充器<b>根本不会执行</b>，{@code MyBatisAutoFillHandler} 里那些
     * 按字段名（{@code hasSetter}）做的判断一次都不会跑到——这里的 {@code createTime}
     * 是靠数据库默认值，而不是靠填充器写进去的。表里若出现
     * {@code bigint NOT NULL} 且无默认值的审计列，缺注解就会报 1364。</p>
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 更新时间（同上：本表没有审计列、时间列有数据库默认值，所以不需要 fill 注解；
     * 没有注解时填充器不会执行，这一列由 MySQL 的 {@code ON UPDATE CURRENT_TIMESTAMP} 维护）
     */
    @TableField
    private LocalDateTime updateTime;
}
