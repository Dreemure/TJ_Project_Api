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
 * 收藏记录，唯一键约束用户、业务 ID 与类型，保证重复收藏幂等。
 * <p>时间字段使用数据库默认值。
 *
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("collect_record")
public class CollectRecord implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键id
     *
     * <p><b>为什么是 {@link IdType#AUTO}</b>：schema 里这一列是
     * {@code bigint NOT NULL AUTO_INCREMENT}，自增值由数据库给。
     * 与 {@link LikedRecord} 的选择理由一致（两张表的建表语句就是同一个模板）。</p>
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 用户id（收藏人）
     */
    @TableField
    private Long userId;

    /**
     * 收藏的业务id（bizType=COURSE 时是课程id）
     */
    @TableField
    private Long bizId;

    /**
     * 收藏的业务类型（schema 默认 'COURSE'，见 {@code CollectRecordServiceImpl#DEFAULT_BIZ_TYPE}）
     */
    @TableField
    private String bizType;

    /**
     * 创建时间（收藏时间）
     *
     * <p>不写 {@code @TableField(fill = FieldFill.INSERT)} 的原因：本表
     * （{@code tj_remark.collect_record}）<b>没有</b> {@code creater/updater} 审计列，
     * 时间列又有 {@code DEFAULT CURRENT_TIMESTAMP} 兜底。</p>
     *
     * <p><b>注意别把它当成"填充器无需注解"的例子</b>：MyBatis-Plus 3.5.x 只在实体存在
     * {@code @TableField(fill = ...)} 时才调用 {@code MetaObjectHandler}，
     * 没有注解时 {@code MyBatisAutoFillHandler} 不会执行，这里的 {@code createTime}
     * 是数据库默认值给的。与 {@link LikedRecord} 保持一致。</p>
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
