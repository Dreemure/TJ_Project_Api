package com.tjxt.payservice.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.payservice.Third.Model.PayStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 支付订单（表 {@code tj_pay.pay_order}）
 * </p>
 *
 * <p>字段与类型依据 {@code db/schema.sql} 第 2140-2167 行的 DDL，列与属性一一对应
 * （{@code biz_order_no → bizOrderNo} 等由 MyBatis-Plus 的下划线转驼峰自动完成）。</p>
 *
 * <p><b>为什么主键用 {@link IdType#ASSIGN_ID} 而不是 DDL 的 AUTO_INCREMENT</b>：
 * DDL 上 {@code id} 确实是 {@code AUTO_INCREMENT}，但 DDL 里
 * {@code AUTO_INCREMENT=1585168008500764674} 这个值本身证明线上一直是
 * <b>应用侧（雪花算法）显式赋值</b>插入的，自增列只是"陪跑"。
 * 老项目 {@code PayOrder} 用的就是 {@code ASSIGN_ID}，切换成 AUTO 会让新建支付单的 id
 * 从当前自增值开始，与历史 id 形态不一致（排障、对账脚本按 id 段筛选时会出错）。
 * 因此保持 1:1，只在此说明差异。</p>
 *
 * <p><b>审计字段</b>：{@code creater/updater/create_time/update_time} 由 tj-common 的
 * {@code MyBatisAutoFillHandler} 自动填充，不加 {@code FieldFill}。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("pay_order")
public class PayOrder implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * id
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 业务订单号（DDL 唯一键，幂等关联键）
     */
    @TableField
    private Long bizOrderNo;

    /**
     * 支付单号（DDL 唯一键）。由 {@code IdWorker.getId()} 生成，提交给第三方作为商户订单号。
     */
    @TableField
    private Long payOrderNo;

    /**
     * 支付用户id
     */
    @TableField
    private Long bizUserId;

    /**
     * 支付渠道编码（取值必须是 {@code PayChannel} 枚举名）
     */
    @TableField
    private String payChannelCode;

    /**
     * 支付金额，单位：分
     */
    @TableField
    private Integer amount;

    /**
     * 支付类型，1：h5，2：小程序，3：公众号，4：扫码（取值见 {@code PayType}）
     */
    @TableField
    private Integer payType;

    /**
     * 支付状态，<b>取值以 {@code db/schema.sql} 的列注释为准</b>：
     * 0：待提交，1：待支付，2：支付超时或取消，3：支付成功。
     * <p>与 {@link PayStatus} 一一对应（NOT_COMMIT/WAIT_BUYER_PAY/TRADE_CLOSED/TRADE_SUCCESS）。</p>
     * <p>⚠ 老项目的字段注释写成了"2：支付成功，3：支付超时或取消"，与 DDL 和枚举都相反，
     * 属于老代码的注释错误；这里按 DDL 更正，代码行为未变（老代码走的就是枚举判定）。</p>
     * <p>注意：<b>这里的 0 是合法业务状态</b>（新建支付单的初始态），
     * 与 DTO/proto 层"status=0 表示无有效结果"的约定不是一回事，见 {@code IPayOrderService#queryPayResult}。</p>
     */
    @TableField
    private Integer status;

    /**
     * 拓展字段，用于传递不同渠道单独处理的字段
     */
    @TableField
    private String expandJson;

    /**
     * 业务端回调接口
     */
    @TableField
    private String notifyUrl;

    /**
     * 业务端回调次数
     */
    @TableField
    private Integer notifyTimes;

    /**
     * 回调状态，0：待回调，1：回调成功，2：回调失败
     */
    @TableField
    private Integer notifyStatus;

    /**
     * 第三方返回业务码
     */
    @TableField
    private String resultCode;

    /**
     * 第三方返回提示信息
     */
    @TableField
    private String resultMsg;

    /**
     * 支付成功时间
     */
    @TableField
    private LocalDateTime paySuccessTime;

    /**
     * 支付超时时间
     */
    @TableField
    private LocalDateTime payOverTime;

    /**
     * 支付二维码链接
     */
    @TableField
    private String qrCodeUrl;

    /**
     * 创建时间（自动填充）
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 更新时间（自动填充）
     */
    @TableField
    private LocalDateTime updateTime;

    /**
     * 创建人（自动填充）
     */
    @TableField
    private Long creater;

    /**
     * 更新人（自动填充）
     */
    @TableField
    private Long updater;

    /**
     * 逻辑删除，0：未删除，1：已删除。
     * <p>DDL 是 {@code tinyint NOT NULL DEFAULT 0}；保持老项目的 {@code Boolean} 映射
     * （MyBatis-Plus 对 tinyint(1) 与 Boolean 的互转是既有的、已在线验证的行为）。</p>
     */
    @TableLogic
    @TableField
    private Boolean deleted;

    /**
     * 是否已支付成功。
     * <p>状态机判定统一走这里，避免业务代码里散落魔法数字。</p>
     */
    public boolean success() {
        return PayStatus.TRADE_SUCCESS.equalsValue(status);
    }

    /**
     * 是否已关闭（超时取消或第三方关闭）。
     */
    public boolean closed() {
        return PayStatus.TRADE_CLOSED.equalsValue(status);
    }

    /**
     * 是否处于"待支付"（已下单、渠道侧等待付款）。
     */
    public boolean waitBuyerPay() {
        return PayStatus.WAIT_BUYER_PAY.equalsValue(status);
    }

    /**
     * 是否"未提交"（支付单已建、还没成功调用渠道下单）。
     */
    public boolean notCommit() {
        return PayStatus.NOT_COMMIT.equalsValue(status);
    }
}
