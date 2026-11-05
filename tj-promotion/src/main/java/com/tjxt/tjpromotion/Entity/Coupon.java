package com.tjxt.tjpromotion.Entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.tjpromotion.Enums.CouponStatus;
import com.tjxt.tjpromotion.Enums.DiscountType;
import com.tjxt.tjpromotion.Enums.ObtainType;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 优惠券实体，使用应用分配的主键；name、specific 列保留转义。
 * <p>审计字段由 MyBatis-Plus 按 fill 注解填充。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("coupon")
public class Coupon implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 优惠券id */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 优惠券名称，可以和活动名称保持一致 */
    @TableField("`name`")
    private String name;

    /** 优惠券类型，1：普通券。目前就一种，保留字段 */
    @TableField
    private Integer type;

    /** 折扣类型，1：满减，2：每满减，3：折扣，4：无门槛 */
    @TableField
    private DiscountType discountType;

    /** 是否限定作用范围，false：不限定，true：限定 */
    @TableField("`specific`")
    private Boolean specific;

    /** 折扣值，如果是满减则存满减金额（分），如果是折扣，则存折扣率，8折就是存 80 */
    @TableField
    private Integer discountValue;

    /** 使用门槛（分），0：表示无门槛 */
    @TableField
    private Integer thresholdAmount;

    /** 最高优惠金额（分），0：表示没有限制 */
    @TableField
    private Integer maxDiscountAmount;

    /** 获取方式：1：手动领取，2：兑换码 */
    @TableField
    private ObtainType obtainWay;

    /** 开始发放时间 */
    @TableField
    private LocalDateTime issueBeginTime;

    /** 结束发放时间 */
    @TableField
    private LocalDateTime issueEndTime;

    /** 优惠券有效期天数，0：表示有效期是指定有效期的 */
    @TableField
    private Integer termDays;

    /** 优惠券有效期开始时间 */
    @TableField
    private LocalDateTime termBeginTime;

    /** 优惠券有效期结束时间 */
    @TableField
    private LocalDateTime termEndTime;

    /** 优惠券配置状态，1：待发放，2：未开始，3：进行中，4：已结束，5：暂停 */
    @TableField
    private CouponStatus status;

    /** 总数量，不超过5000 */
    @TableField
    private Integer totalNum;

    /** 已发行数量，用于判断是否超发 */
    @TableField
    private Integer issueNum;

    /** 已使用数量 */
    @TableField
    private Integer usedNum;

    /** 每个人限领的数量，默认1 */
    @TableField
    private Integer userLimit;

    /** 拓展参数字段，保留字段 */
    @TableField
    private String extParam;

    /** 创建时间（tj-common 自动填充） */
    @TableField
    private LocalDateTime createTime;

    /** 更新时间（tj-common 自动填充） */
    @TableField
    private LocalDateTime updateTime;

    /**
     * 创建人
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：没有它 MP 不调用
     * {@code MyBatisAutoFillHandler}，而本列是 {@code bigint DEFAULT NULL}
     * （schema 第 2838 行）——插入不报错，但审计列静默变 NULL，
     * 记不住这张券是谁创建的。（原先的注释写"由填充器自动填充、无需 FieldFill 注解"，
     * 那是错的：没有注解填充器一次都不会执行。）</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 更新人
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有它插入/更新都不会填
     * （原因同上），本列 {@code bigint DEFAULT NULL}（schema 第 2839 行），
     * 于是谁改过这张券也记不住。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;
}
