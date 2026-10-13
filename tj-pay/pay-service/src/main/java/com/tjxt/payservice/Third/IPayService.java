package com.tjxt.payservice.Third;

import com.tjxt.payservice.Third.Model.PayStatusResponse;
import com.tjxt.payservice.Third.Model.PrepayResponse;
import com.tjxt.payservice.Third.Model.RefundResponse;
import com.tjxt.tjcommon.Exceptions.CommonException;

/**
 * 统一支付服务接口：屏蔽支付宝/微信的差异，业务层只依赖它。
 *
 * <p><b>方法签名与老项目 {@code com.tianji.pay.third.IPayService} 完全一致</b>（老项目被
 * 业务层 {@code PayOrderServiceImpl}/{@code RefundOrderServiceImpl} 直接调用），
 * 所以这里的方法名、参数顺序、返回类型都不能改，否则两边编译不过。</p>
 *
 * <p><b>实现类按渠道注册为不同 Bean</b>：Bean 名就是渠道编码（{@code PayConstants.ALI_CHANNEL_CODE} /
 * {@code WX_CHANNEL_CODE}），业务层用 {@code Map<String, IPayService>} 按渠道取用，
 * 新增渠道时不需要改动调用方。</p>
 */
public interface IPayService {

    /**
     * 创建预支付订单（扫码支付）。
     *
     * @param title   订单标题（展示给用户）
     * @param orderNo 支付单号（渠道侧的商户订单号）
     * @param amount  金额，单位：分
     * @return 预支付结果，成功时含支付链接
     */
    PrepayResponse createPrepayOrder(String title, String orderNo, Integer amount);

    /**
     * 创建小程序预支付订单（JSAPI）。
     *
     * <p>与 {@link #createPrepayOrder} 的差别有两处，都是渠道侧的硬要求：
     * <ol>
     *   <li>{@code trade_type} 必须是 {@code JSAPI} 而不是 {@code NATIVE}；</li>
     *   <li>必须带 {@code openid} —— 微信靠它确定"付给哪个用户"，
     *       缺失时统一下单会直接返回 {@code trade_type=JSAPI 时必传 openid}。</li>
     * </ol>
     * 成功时 {@link PrepayResponse} 里带的是二次签名后的五个参数
     * （{@code prepayId/nonceStr/timeStamp/signType/paySign}），**不是**支付链接。</p>
     *
     * <p><b>为什么用 default 方法而不是新增抽象方法</b>：
     * 这个接口的既有方法签名必须与老项目保持一致（见类注释），而且 {@code AliPayService}
     * 等其它渠道不需要小程序支付。用 default 让"不支持的渠道"自动获得一个
     * **说清原因**的异常，既不破坏已有实现类，也不强求它们写一个空实现。</p>
     *
     * @param title   订单标题
     * @param orderNo 支付单号
     * @param amount  金额，单位：分
     * @param openId  用户在本小程序下的 openid
     * @return 预支付结果，成功时含小程序调起支付所需的参数
     */
    default PrepayResponse createMiniAppPrepayOrder(String title, String orderNo, Integer amount, String openId) {
        throw new CommonException("当前支付渠道不支持小程序支付");
    }

    /**
     * 查询支付单状态。
     *
     * @param payOrderNo 支付单号
     * @return 支付状态；{@code success=false} 表示查询动作本身失败
     */
    PayStatusResponse queryPayOrderStatus(String payOrderNo);

    /**
     * 申请退款。
     *
     * @param payOrderNo    原支付单号
     * @param refundOrderNo 退款单号
     * @param refundAmount  退款金额，单位：分
     * @param totalAmount   原订单金额，单位：分
     * @return 退款结果
     */
    RefundResponse refundOrder(String payOrderNo, String refundOrderNo, Integer refundAmount, Integer totalAmount);

    /**
     * 查询退款单状态。
     *
     * @param orderNo       原支付单号
     * @param refundOrderNo 退款单号
     * @return 退款结果
     */
    RefundResponse queryRefundStatus(String orderNo, String refundOrderNo);
}
