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
 * 课程评价（对应 {@code tj_course.course_evaluation}）。
 *
 * <p><b>为什么"一个用户对一门课只有一条评价"</b>：表上有唯一键
 * {@code uk_user_course(user_id, course_id)}。所以重复提交可以被数据库兜住，
 * Service 里"先查后插 + 捕获唯一键冲突"是真正幂等的
 * （与 {@code CollectRecord} 的思路一致；{@code liked_record} 没有唯一键，那里只能先查后插）。</p>
 *
 * <p><b>为什么匿名要单独存一列而不是"提交时把 userId 抹掉"</b>：匿名只影响<b>展示</b>，
 * 不影响数据归属 —— 抹掉 userId 就再也做不了"同一用户只能评价一次"的约束，
 * 也没法追溯刷评。所以 user_id 一律照存，匿名与否交给出参层决定（见
 * {@code CourseEvaluationServiceImpl#toVoList}）。</p>
 *
 * @author 虎哥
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
