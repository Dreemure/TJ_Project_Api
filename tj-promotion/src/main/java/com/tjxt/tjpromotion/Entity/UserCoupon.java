package com.tjxt.tjpromotion.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.tjpromotion.Enums.UserCouponStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 用户领取优惠券的记录，是真正使用的优惠券信息（表 {@code user_coupon}）
 * </p>
 * <p>
 * 表结构依据 {@code db/schema.sql} 的 {@code tj_promotion.user_coupon}（第 2807 行）：
 * id / user_id / coupon_id / term_begin_time / term_end_time / used_time / status / create_time / update_time。
 * 主键没有 AUTO_INCREMENT，用 {@link IdType#ASSIGN_ID}。
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("user_coupon")
public class UserCoupon implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 用户券id */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 优惠券的拥有者 */
    @TableField
    private Long userId;

    /** 优惠券模板id（coupon.id） */
    @TableField
    private Long couponId;

    /** 优惠券有效期开始时间 */
    @TableField
    private LocalDateTime termBeginTime;

    /** 优惠券有效期结束时间 */
    @TableField
    private LocalDateTime termEndTime;

    /** 优惠券使用时间（核销时间） */
    @TableField
    private LocalDateTime usedTime;

    /** 优惠券状态，1：未使用，2：已使用，3：已失效 */
    @TableField
    private UserCouponStatus status;

    /** 创建时间（tj-common 自动填充） */
    @TableField
    private LocalDateTime createTime;

    /** 更新时间（tj-common 自动填充） */
    @TableField
    private LocalDateTime updateTime;
}
