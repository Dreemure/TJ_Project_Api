package com.tjxt.tjcourse.Entity;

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
 * 课程评价，同一用户与课程由唯一键约束重复提交。
 * <p>匿名只影响展示，不抹除 userId，保留归属与幂等约束。
 *
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("course_evaluation")
public class CourseEvaluation implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 评价id
     *
     * <p>用 {@link IdType#AUTO}：建表语句是 {@code bigint NOT NULL AUTO_INCREMENT}，
     * 自增值由数据库给（与 {@code CollectRecord} / {@code LikedRecord} 一致）。</p>
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 课程id */
    @TableField
    private Long courseId;

    /** 评价人id（匿名也照存，只影响展示） */
    @TableField
    private Long userId;

    /** 评分：1-5 星 */
    @TableField
    private Integer score;

    /** 评价内容 */
    @TableField
    private String content;

    /** 是否匿名：0-实名，1-匿名 */
    @TableField
    private Boolean anonymous;

    /**
     * 评价时间
     *
     * <p>不写 {@code @TableField(fill = ...)}：本表没有 {@code creater/updater} 审计列，
     * 时间列又有 {@code DEFAULT CURRENT_TIMESTAMP} 兜底，由数据库维护即可。
     * （注意：MyBatis-Plus 只在实体存在 {@code @TableField(fill = ...)} 时才调用
     * {@code MetaObjectHandler}，这里没有注解，填充器不会执行。）</p>
     */
    @TableField
    private LocalDateTime createTime;

    /** 更新时间（同上：由 MySQL 的 {@code ON UPDATE CURRENT_TIMESTAMP} 维护） */
    @TableField
    private LocalDateTime updateTime;
}
