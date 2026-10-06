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
 * <p>表结构依据 {@code db/schema.sql} 的 {@code tj_trade.cart}（第 2289 行）：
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

    /** 创建时间（由 tj-common 的 MyBatisAutoFillHandler 自动填充，无需 FieldFill 注解） */
    @TableField
    private LocalDateTime createTime;

    /** 更新时间（同上，自动填充） */
    @TableField
    private LocalDateTime updateTime;
}
