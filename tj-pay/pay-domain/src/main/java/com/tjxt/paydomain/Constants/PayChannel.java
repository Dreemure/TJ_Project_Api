package com.tjxt.paydomain.Constants;

import com.tjxt.tjcommon.Utils.StringUtils;
import lombok.Getter;

/**
 * 支付渠道枚举。
 *
 * <p>枚举名就是渠道编码本身（{@code wxPay}/{@code aliPay}），这是**对外契约**：
 * 老项目 {@code com.tianji.pay.sdk.constants.PayChannel} 以枚举名作为渠道码落库、
 * 传输，并且 {@link com.tjxt.paydomain.Constants.PayConstants#ALI_CHANNEL_CODE}、
 * {@link com.tjxt.paydomain.Constants.PayConstants#WX_CHANNEL_CODE} 两个常量也直接
 * 写死成这两个名字。因此这里保持 1:1 迁移，不改成数字码——改名字等于改协议。</p>
 *
 * <p>为什么保留 {@link #desc(String)} 而不是让调用方自己 {@code valueOf}：
 * 入参来自外部（渠道码可能为空或非法），需要有统一的兜底口径。
 * <b>注意：这里相对老项目做了一处有意增强</b> —— 老实现约定"空值返回空串、<b>非法值抛
 * IllegalArgumentException</b>"，而非法值真出现时（库里存量的历史渠道码）会让整页展示接口 500；
 * 现在改成"非法值原样返回码值"，详见 {@link #desc(String)}。</p>
 */
@Getter
public enum PayChannel {
    wxPay("微信支付"),
    aliPay("支付宝支付"),
    ;

    /**
     * 渠道中文描述，仅用于展示/日志。
     */
    private final String desc;

    PayChannel(String desc) {
        this.desc = desc;
    }

    /**
     * 按渠道编码取描述。
     *
     * <p><b>相对老项目的有意增强（老行为是 500）</b>：老实现直接
     * {@code PayChannel.valueOf(value).getDesc()}，遇到"非空但枚举不认识"的渠道码会抛
     * {@link IllegalArgumentException}。调用方是展示型查询
     * （{@code OrderDetailServiceImpl} 的订单分页 / 订单进度、{@code RefundApplyServiceImpl} 的退款单查询），
     * 异常会一路冒到全局异常处理 → <b>一条脏数据就让整页 500</b>。</p>
     *
     * <p>这里只对"非空但非法"兜底为<b>原样返回码值</b>：前端能直接看到那个不认识的码，排查有据，
     * 也不用为了展示一个渠道名让整个查询失败。<b>已知码的映射语义完全不变</b>
     * （{@code wxPay}/{@code aliPay} 仍返回各自的中文描述，空白值仍返回空串）。</p>
     *
     * @param value 渠道编码（枚举名，例如 aliPay）
     * @return 渠道中文描述；value 为空白时返回空串；value 非空但枚举不认识时原样返回 value
     */
    public static String desc(String value) {
        if (StringUtils.isBlank(value)) {
            return "";
        }
        try {
            return PayChannel.valueOf(value).getDesc();
        } catch (IllegalArgumentException e) {
            // 未知渠道码：兜底为原样返回（不是"未知"），便于从页面上直接看出库里存的是什么
            return value;
        }
    }
}
