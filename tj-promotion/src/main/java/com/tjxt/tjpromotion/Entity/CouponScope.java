package com.tjxt.tjpromotion.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;

/**
 * <p>
 * 优惠券作用范围信息（表 {@code coupon_scope}）
 * </p>
 * <p>
 * 表结构依据 {@code db/schema.sql} 的 {@code tj_promotion.coupon_scope}（第 2782 行）：
 * id / type / coupon_id / biz_id。该表没有审计字段。
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("coupon_scope")
public class CouponScope implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 主键（schema 中是 AUTO_INCREMENT，故用 {@link IdType#AUTO}） */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 范围限定类型：1-分类，2-课程，等等 */
    @TableField
    private Integer type;

    /** 优惠券id */
    @TableField
    private Long couponId;

    /** 优惠券作用范围的业务id，例如分类id、课程id */
    @TableField
    private Long bizId;
}
