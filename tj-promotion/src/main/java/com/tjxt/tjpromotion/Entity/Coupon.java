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
 * <p>
 * 优惠券的规则信息（表 {@code coupon}）
 * </p>
 * <p>
 * 表结构依据 {@code db/schema.sql} 的 {@code tj_promotion.coupon}：
 * id / name / type / discount_type / specific / discount_value / threshold_amount /
 * max_discount_amount / obtain_way / issue_begin_time / issue_end_time / term_days /
 * term_begin_time / term_end_time / status / total_num / issue_num / used_num / user_limit /
 * ext_param / 审计四字段。
 * </p>
 * <p>
 * 两处与旧项目一致的细节：
 * <ul>
 *   <li>{@code name} 与 {@code specific} 是 MySQL 关键字，必须用反引号转义；</li>
 *   <li>主键在 schema 里没有 AUTO_INCREMENT，所以用 {@link IdType#ASSIGN_ID}（雪花）由应用侧生成。</li>
 * </ul>
 * 审计字段（create_time/update_time/creater/updater）：本表（{@code db/schema.sql} 的
 * {@code tj_promotion.coupon}，第 2815 行）<b>确实有</b> {@code creater/updater} 列
 * （第 2838-2839 行，都是 {@code bigint DEFAULT NULL}），所以 {@code creater} 加了
 * {@code @TableField(fill = FieldFill.INSERT)}、{@code updater} 加了
 * {@code @TableField(fill = FieldFill.INSERT_UPDATE)}——<b>不是</b>"不用加注解"。
 * MP 3.5.x 只在字段带 {@code fill} 注解时才调用 tj-common 的
 * {@code MyBatisAutoFillHandler}（门是 {@code TableInfo.isWithInsertFill()}，
 * 由注解纯推导），没有注解时填充器一次都不执行：插入不报错，但审计列静默变 NULL，
 * 优惠券"谁建的/谁改的"（谁发的券、谁改的库存）就查不出来了。
 * {@code create_time/update_time} 有 {@code DEFAULT CURRENT_TIMESTAMP} 兜底。</p>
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
