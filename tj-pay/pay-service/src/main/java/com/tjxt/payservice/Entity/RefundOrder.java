package com.tjxt.payservice.Entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.payservice.Third.Model.RefundStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 退款订单（表 {@code tj_pay.refund_order}）
 * </p>
 *
 * <p>字段与类型依据 {@code db/schema.sql} 的 DDL。</p>
 *
 * <p><b>主键策略与审计字段</b>：同 {@code PayOrder} —— {@code id} 保持
 * {@link IdType#ASSIGN_ID}（DDL 的 {@code AUTO_INCREMENT=1588164197026390019} 同样说明
 * 线上是应用侧赋雪花 id）。审计字段原先的"已知缺口"已补齐：
 * {@code creater → @TableField(fill = FieldFill.INSERT)}、
 * {@code updater → @TableField(fill = FieldFill.INSERT_UPDATE)}。
 * {@code refund_order} 的 {@code creater/updater} 是
 * {@code bigint NOT NULL DEFAULT '0'}，缺注解不报 1364，但审计列会<b>静默落 0</b>
 * ——退款单的"谁建的/谁改的"（例如手工对账补单是谁操作的）会查不出来。</p>
 *
 * <p><b>⚠ status 语义存在"DDL 注释 vs 代码枚举"冲突，本类以代码枚举为准</b>：
 * DDL 注释写的是「0：未提交，1：退款中，2：退款失败，3：退款成功」，
 * 而老代码实际使用的 {@link RefundStatus} 是「0:未提交, 1:未知/进行中, 2:退款成功, 3:退款失败」
 * —— 2 与 3 的含义正好相反。老代码全链路（{@code RefundOrder.success()/failed()}、
 * 定时对账、第三方层 {@code RefundResponse.refundSuccess()}）走的都是枚举，且线上
 * {@code refund_order} 存量数据里 status=2 的记录 result_msg 是 'Business Failed'
 * 这类失败文案，说明 DDL 注释才是错的。
 * 为避免"改了行为"，本类严格跟随枚举，并在报告里把这个不一致单独提出，交由上游确认。</p>
 *
 * <p>另注：{@code biz_refund_order_no} 上只有普通索引（{@code KEY index_biz_order_id}）
 * <b>没有唯一约束</b>，所以"同一子订单不能被重复退款"只能靠分布式锁 + 状态机保证，
 * 见 {@code RefundOrderServiceImpl#applyRefund}。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("refund_order")
public class RefundOrder implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 业务端已支付的订单id
     */
    @TableField
    private Long bizOrderNo;

    /**
     * 业务端要退款的订单id，也就是子订单id（退款幂等键）
     */
    @TableField
    private Long bizRefundOrderNo;

    /**
     * 付款时传入的支付单号，提交给第三方的那个
     */
    @TableField
    private Long payOrderNo;

    /**
     * 退款单号，每次退款的唯一标示（由 {@code IdWorker.getId()} 生成，作为渠道的 out_refund_no）
     */
    @TableField
    private Long refundOrderNo;

    /**
     * 本次退款金额，单位：分
     */
    @TableField
    private Integer refundAmount;

    /**
     * 总金额，单位：分
     */
    @TableField
    private Integer totalAmount;

    /**
     * 是否是拆单（部分）退款。
     * <p><b>为什么显式写列名</b>：属性名以 {@code is} 开头，MyBatis-Plus 不同版本对
     * "是否剥掉 is 前缀"的处理有过变化，不显式指定会得到 {@code is_split} 或 {@code split}
     * 两种结果中的一种，且只会在运行期报 SQL 错误。显式列名让映射与版本无关。</p>
     */
    @TableField("is_split")
    private Boolean isSplit;

    /**
     * 支付渠道编码（取值必须是 {@code PayChannel} 枚举名）
     */
    @TableField
    private String payChannelCode;

    /**
     * 第三方交易编码
     */
    @TableField
    private String resultCode;

    /**
     * 第三方交易信息
     */
    @TableField
    private String resultMsg;

    /**
     * 退款状态，取值见 {@link RefundStatus}：0：未提交，1：退款中/未知，2：退款成功，3：退款失败
     */
    @TableField
    private Integer status;

    /**
     * 退款渠道（取值见 {@code RefundChannelEnum}）
     */
    @TableField
    private String refundChannel;

    /**
     * 业务端退款通知失败次数
     */
    @TableField
    private Integer notifyFailedTimes;

    /**
     * 退款接口通知状态，0：待通知，1：通知成功，2：通知中，3：通知失败
     */
    @TableField
    private Integer notifyStatus;

    /**
     * 退款单据创建时间（自动填充）
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 退款单据修改时间（自动填充）
     */
    @TableField
    private LocalDateTime updateTime;

    /**
     * 单据创建人，一般手动对账产生的单据才有值
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：本表（{@code db/schema.sql} 的
     * {@code tj_pay.refund_order}，第 2255 行）的 {@code creater} 是
     * {@code bigint NOT NULL DEFAULT '0'}（第 2273 行），漏注解不会报 1364，
     * 而是<b>静默落成 0</b>——手工对账补的单据记不住是谁补的。
     * 注解是填充器的开关：MP 3.5.x 只在字段带 {@code @TableField(fill = ...)} 时
     * 才调用 {@code MyBatisAutoFillHandler}（门是 {@code TableInfo.isWithInsertFill()}，
     * 由注解纯推导），没有注解时填充器一次都不执行。</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 单据修改人，一般手动对账产生的单据才有值
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有它插入/更新都不会填
     * （原因同上），本列 {@code bigint NOT NULL DEFAULT '0'}（schema 第 2274 行），
     * 于是谁改的也记不住。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;

    /**
     * 逻辑删除，0：未删除，1：已删除
     */
    @TableLogic
    @TableField
    private Boolean deleted;

    /**
     * 是否退款成功。
     */
    public boolean success() {
        return RefundStatus.SUCCESS.equalsValue(status);
    }

    /**
     * 是否退款失败（终态，不再重试）。
     */
    public boolean failed() {
        return RefundStatus.FAILED.equalsValue(status);
    }

    /**
     * 是否结果未知（渠道还在处理；<b>不能当失败处理</b>，否则会重复退款）。
     */
    public boolean unknown() {
        return RefundStatus.UN_KNOWN.equalsValue(status);
    }

    /**
     * 是否"退款请求未提交"（可重新提交退款）。
     */
    public boolean notCommit() {
        return RefundStatus.NOT_COMMIT.equalsValue(status);
    }
}
