package com.tjxt.tjpromotion.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.tjpromotion.Enums.ExchangeCodeStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 兑换码（表 {@code exchange_code}）
 * </p>
 * <p>
 * 表结构依据 {@code db/schema.sql} 的 {@code tj_promotion.exchange_code}（第 2792 行）：
 * id / code / status / user_id / type / exchange_target_id / create_time / expired_time / update_time。
 * </p>
 * <p>
 * 主键是 {@code int NOT NULL}（不是自增）：兑换码的 id 就是 Redis 自增出来的"序列号"，
 * 生成时由业务侧指定，所以用 {@link IdType#INPUT}，不能让 MyBatis-Plus 生成。
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("exchange_code")
public class ExchangeCode implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 兑换码id（= Redis 生成的序列号） */
    @TableId(value = "id", type = IdType.INPUT)
    private Integer id;

    /** 兑换码（10 位 Base32 密文） */
    @TableField
    private String code;

    /** 兑换码状态，1：待兑换，2：已兑换，3：兑换活动已结束 */
    @TableField
    private ExchangeCodeStatus status;

    /** 兑换人 */
    @TableField
    private Long userId;

    /** 兑换类型，1：优惠券，以后再添加其它类型 */
    @TableField
    private Integer type;

    /** 兑换码目标id，例如兑换优惠券，该id则是优惠券的配置id */
    @TableField
    private Long exchangeTargetId;

    /** 创建时间（tj-common 自动填充） */
    @TableField
    private LocalDateTime createTime;

    /** 兑换码过期时间 */
    @TableField
    private LocalDateTime expiredTime;

    /** 更新时间（tj-common 自动填充） */
    @TableField
    private LocalDateTime updateTime;
}
