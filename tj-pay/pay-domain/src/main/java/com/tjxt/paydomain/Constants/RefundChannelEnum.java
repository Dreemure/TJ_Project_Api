package com.tjxt.paydomain.Constants;

import com.tjxt.tjcommon.Utils.StringUtils;
import lombok.Getter;

/**
 * 退款渠道枚举（支付宝/微信回传的退款资金渠道）。
 *
 * <p>枚举名对应的就是第三方返回的渠道标识（支付宝 side 的 {@code refundDetailItem} 里的
 * 渠道码，例如 {@code ALIPAYACCOUNT}、{@code PCREDIT}），**大小写敏感**：
 * 第三方回传 {@code ALIPAYACCOUNT} 这类全大写值，因此枚举名必须保持全大写原样。</p>
 *
 * <p>{@link #desc(String)} 的兜底语义与 {@code PayChannel} 保持一致（空白值返回空串、
 * 非空但枚举不认识的码原样返回码值），因为两者都被"查退款结果"同一条链路调用，
 * 行为不一致会导致前端展示时好时坏。老实现是"非法值抛 IllegalArgumentException"，
 * 那是会让整页 500 的行为，见 {@link #desc(String)}。</p>
 */
@Getter
public enum RefundChannelEnum {
    COUPON("支付宝红包"),
    ALIPAYACCOUNT("支付宝账户"),
    POINT("集分宝"),
    DISCOUNT("折扣券"),
    PCARD("预付卡"),
    MCARD("商家储值卡"),
    MDISCOUNT("商户优惠券"),
    MCOUPON("商户红包"),
    PCREDIT("蚂蚁花呗"),
    BANKCARD("银行卡"),
    MONEYFUND("余额宝"),
    VOUCHER("券"),
    ORIGINAL("原路退款"),
    BALANCE("退回到余额"),
    OTHER_BALANCE("其他余额账户"),
    OTHER_BANKCARD("其他银行卡"),
    ;

    /**
     * 渠道中文描述，仅用于展示。
     */
    private final String desc;

    RefundChannelEnum(String desc) {
        this.desc = desc;
    }

    /**
     * 按退款渠道码取描述。
     *
     * <p><b>相对老项目的有意增强（老行为是 500）</b>：老实现直接
     * {@code RefundChannelEnum.valueOf(value).getDesc()}。退款渠道码是第三方（支付宝/微信）
     * 回传的，枚举不可能穷举全部取值（第三方会新增资金渠道），遇到"非空但不认识"的码就抛
     * {@link IllegalArgumentException}，会让 <b>订单分页 / 退款单查询整页 500</b>。</p>
     *
     * <p>这里只对"非空但非法"兜底为<b>原样返回码值</b>：既保证页面能出来，也把第三方的原始渠道码
     * 透出给排查用。<b>已知码的映射语义完全不变</b>（例如 {@code ALIPAYACCOUNT} 仍返回"支付宝账户"，
     * 空白值仍返回空串）。</p>
     *
     * @param value 退款渠道码（枚举名，例如 ALIPAYACCOUNT）
     * @return 渠道中文描述；value 为空白时返回空串；value 非空但枚举不认识时原样返回 value
     */
    public static String desc(String value) {
        if (StringUtils.isBlank(value)) {
            return "";
        }
        try {
            return RefundChannelEnum.valueOf(value).getDesc();
        } catch (IllegalArgumentException e) {
            // 第三方新增/未知渠道码：兜底为原样返回（不是"未知"），便于从页面上直接看出原始的码
            return value;
        }
    }
}
