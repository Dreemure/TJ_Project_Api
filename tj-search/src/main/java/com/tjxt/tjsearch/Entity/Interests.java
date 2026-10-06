package com.tjxt.tjsearch.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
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
 * 用户兴趣表，保存感兴趣的二级分类id
 * </p>
 *
 * <p>表结构依据 {@code db/schema.sql} 的 {@code tj_search.interests}（第 2252 行）：
 * {@code id bigint NOT NULL}（<b>没有 AUTO_INCREMENT</b>，主键就是用户id）、
 * {@code interests varchar(255)}（逗号分隔的二级分类id）、
 * {@code create_time}/{@code update_time}（DDL 里带 DEFAULT CURRENT_TIMESTAMP）。</p>
 *
 * <p>因为主键是"用户id"而不是自增列，所以 {@code @TableId} 用 {@link IdType#INPUT}
 * （与老项目一致）；审计字段由 tj-common 的 {@code MyBatisAutoFillHandler} 自动填充，
 * 按项目约定<b>不加</b> {@code FieldFill} 注解。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("interests")
public class Interests implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，对应用户id
     */
    @TableId(value = "id", type = IdType.INPUT)
    private Long id;

    /**
     * 感兴趣的二级分类id，以逗号分隔，例如：120,220,330
     */
    private String interests;

    /**
     * 创建时间（自动填充）
     */
    private LocalDateTime createTime;

    /**
     * 更新时间（自动填充）
     */
    private LocalDateTime updateTime;
}
