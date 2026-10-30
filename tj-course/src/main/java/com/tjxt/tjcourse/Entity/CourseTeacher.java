package com.tjxt.tjcourse.Entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 课程老师关系表草稿
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("course_teacher")
public class CourseTeacher implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 课程老师关系id
     */
    @TableId(value = "id",type = IdType.AUTO)
    private Long id;

    /**
     * 课程id
     */
    @TableField
    private Long courseId;

    /**
     * 老师id
     */
    @TableField
    private Long teacherId;

    /**
     * 用户端是否展示
     */
    @TableField
    private Integer isShow;

    /**
     * 序号
     */
    @TableField
    private Integer cIndex;

    /**
     * 部门id
     */
    @TableField
    private Long depId;

    /**
     * 创建时间
     *
     * <p>★ 必须带 {@code fill}：{@code course_teacher} 是**全库唯一**一张
     * {@code create_time}/{@code update_time} 为 {@code datetime NOT NULL} 且**没有 DEFAULT** 的表
     * （其余表的这两列都有 {@code DEFAULT CURRENT_TIMESTAMP}）。少了这个注解，插入必报
     * 1364 Field 'create_time' doesn't have a default value。
     *
     * <p><b>为什么"有注解"才写得进去</b>：MP 的 {@code BaseStatementHandler} 先算好 INSERT 的 SQL 文本
     * （动态 {@code <if>} 在这一刻求值），之后才构造 {@code MybatisParameterHandler} 去执行填充 ——
     * 也就是**填充永远晚于 SQL 文本生成**。没有 fill 注解的字段会被包成
     * {@code <if test="createTime != null">}，而那一刻它还是 null ⇒ 该列根本不出现在 INSERT 里，
     * 于是既拿不到填充值、也拿不到 DB 默认值。
     */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /**
     * 更新时间
     *
     * <p>★ 必须带 {@code fill}：理由同 {@link #createTime}（本表这两列都没有 DEFAULT）。
     * 用 {@code INSERT_UPDATE} 而不是 {@code INSERT} —— 更新时也要由填充器写入新时间。
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    /**
     * 创建人
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：MP 3.5.x 只在字段上有
     * {@code @TableField(fill = ...)} 时才会调用 {@code MyBatisAutoFillHandler}；
     * 而本表的 {@code creater} 是 {@code bigint NOT NULL} 且无默认值，
     * 漏了注解插入会直接报 {@code 1364 Field 'creater' doesn't have a default value}。</p>
     *
     * <p>本表尤其不能漏：{@code course_teacher} 的 {@code create_time/update_time} 也是
     * {@code datetime NOT NULL} 且<b>没有</b> {@code DEFAULT}（全库仅此一张），
     * 而填充器只有在本注解存在时才会被调用——注解一漏，四列一起触发 1364。</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 更新人
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有注解填充器不会执行
     * （原因同上），而 {@code updater} 同样是 {@code bigint NOT NULL} 无默认值。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;

    /**
     * 逻辑删除
     */
    @TableLogic
    private Integer deleted;
}
