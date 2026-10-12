package com.tjxt.tjtrade.Entity;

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
 * 购物车条目信息，也就是购物车中的课程
 * </p>
 *
 * <p>表结构依据 {@code db/schema.sql} 的 {@code tj_trade.cart}：
 * id / user_id / course_id / cover_url / course_name / price / create_time / update_time。
 * 该表<b>没有</b> creater / updater / deleted 三列，因此不要给实体加这三个字段
 * （加了会让 MyBatis-Plus 拼出多余的列导致 SQL 报错）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("cart")
public class Cart implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 购物车条目id
     * <p>schema 中该列是 {@code bigint NOT NULL} 且无 AUTO_INCREMENT，故用雪花（ASSIGN_ID）由应用侧生成。</p>
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 用户id */
    @TableField
    private Long userId;

    /** 课程id */
    @TableField
    private Long courseId;

    /** 课程封面路径 */
    @TableField
    private String coverUrl;

    /** 课程名称 */
    @TableField
    private String courseName;

    /** 单价，单位分 */
    @TableField
    private Integer price;

    /**
     * 创建时间
     *
     * <p><b>为什么没有 {@code @TableField(fill = FieldFill.INSERT)}</b>：本表
     * （{@code db/schema.sql} 的 {@code tj_trade.cart}）<b>没有</b>
     * {@code creater/updater} 审计列，时间列又有 {@code DEFAULT CURRENT_TIMESTAMP}
     * 兜底，所以这里不需要注解。</p>
     *
     * <p><b>但不要从这里得出"tj-common 的填充器不需要注解"的结论</b>：MyBatis-Plus 3.5.x
     * 只在实体存在 {@code @TableField(fill = ...)} 时才会调用 {@code MetaObjectHandler}
     * （门是 {@code TableInfo.isWithInsertFill()/isWithUpdateFill()}，由注解纯推导）。
     * 也就是说没有注解时填充器<b>根本不会执行</b>，{@code MyBatisAutoFillHandler} 里那些
     * 按字段名（{@code hasSetter}）做的判断一次都不会跑到——这里的 {@code createTime}
     * 是靠数据库默认值，而不是靠填充器写进去的。旧注释写的"由 MyBatisAutoFillHandler
     * 自动填充，无需 FieldFill 注解"是错的。</p>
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
