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
 * 退款订单，主键由应用分配；操作人字段声明自动填充。
 * <p>状态以 RefundStatus 为准，不依据 DDL 中的旧注释调整取值。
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
     * 是否全额退款（退款金额等于订单金额）。
     * <p>当前业务是 1:1 退款：金额相等即全额，字段暂无读取方；不要把它当作“分笔退款”开关，
     * 将来要支持分笔退款时新增 refund_type 字段。</p>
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
     * @return 本次条件判断的结果
     */
    public boolean success() {
        return RefundStatus.SUCCESS.equalsValue(status);
    }

    /**
     * 是否退款失败（终态，不再重试）。
     * @return 本次条件判断的结果
     */
    public boolean failed() {
        return RefundStatus.FAILED.equalsValue(status);
    }

    /**
     * 是否结果未知（渠道还在处理；<b>不能当失败处理</b>，否则会重复退款）。
     * @return 本次条件判断的结果
     */
    public boolean unknown() {
        return RefundStatus.UN_KNOWN.equalsValue(status);
    }

    /**
     * 是否"退款请求未提交"（可重新提交退款）。
     * @return 本次条件判断的结果
     */
    public boolean notCommit() {
        return RefundStatus.NOT_COMMIT.equalsValue(status);
    }
}
