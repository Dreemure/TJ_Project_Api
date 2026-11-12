package com.tjxt.payservice.Third;

import com.alipay.api.AlipayApiException;
import com.alipay.api.domain.AlipayTradeFastpayRefundQueryModel;
import com.alipay.api.domain.AlipayTradePrecreateModel;
import com.alipay.api.domain.AlipayTradeQueryModel;
import com.alipay.api.domain.AlipayTradeRefundModel;
import com.alipay.api.domain.TradeFundBill;
import com.alipay.api.response.AlipayTradeFastpayRefundQueryResponse;
import com.alipay.api.response.AlipayTradePrecreateResponse;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.alipay.api.response.AlipayTradeRefundResponse;
import com.ijpay.alipay.AliPayApi;
import com.ijpay.alipay.AliPayApiConfig;
import com.tjxt.paydomain.Constants.PayConstants;
import com.tjxt.payservice.Third.Config.PayProperties;
import com.tjxt.payservice.Third.Model.PayStatus;
import com.tjxt.payservice.Third.Model.PayStatusResponse;
import com.tjxt.payservice.Third.Model.PrepayResponse;
import com.tjxt.payservice.Third.Model.RefundResponse;
import com.tjxt.payservice.Third.Model.RefundStatus;
import com.tjxt.tjcommon.Exceptions.CommonException;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;

/**
 * 支付宝渠道实现（基于 <b>IJPay 2.8.4</b>）。
 *
 * <p><b>与老实现的差异</b>：老项目用的是 {@code alipay-easysdk} 的 {@code Factory.Payment.*} 门面
 * （依赖全局 {@code Factory} 初始化）；这里改为 IJPay，
 * 并且**全部使用"显式传 AlipayClient"的重载**（{@code AliPayApi.xxxToResponse(client, ...)}），
 * 不依赖任何静态全局状态 —— 多实例部署或多商户扩展时不会串配置。</p>
 *
 * <p><b>金额单位</b>：本项目的金额一律用"分"（Integer），支付宝接口要"元"字符串，
 * 所以进出口各做一次转换。老实现的 {@code transferAmount2String} 用
 * {@code new MathContext(2)} 做除法会丢精度（例如 10001 分 → 100 元），
 * 这里改成先 {@code movePointLeft(2)} 再用 {@code setScale(2)}，语义是精确的。</p>
 */
@Slf4j
@Service(PayConstants.ALI_CHANNEL_CODE)
@RequiredArgsConstructor
public class AliPayService implements IPayService {

    private final PayProperties payProperties;

    /** IJPay 的支付宝客户端配置（由 {@code PayConfig} 构建） */
    private final AliPayApiConfig aliPayApiConfig;

    @Override
    public PrepayResponse createPrepayOrder(String title, String orderNo, Integer amount) {
        // 1.动态拼接回调地址：与老项目同一规则
        String notifyUrl = payProperties.getNotifyHost() + "/notify/" + PayConstants.ALI_CHANNEL_CODE;

        // 2.组装业务参数（扫码支付＝当面付 precreate）
        AlipayTradePrecreateModel model = new AlipayTradePrecreateModel();
        model.setSubject(title);
        model.setOutTradeNo(orderNo);
        model.setTotalAmount(fen2yuan(amount));

        // 3.调用（第二个参数是 IJPay 透传给 doExecute 的标识位，本场景固定 false）
        try {
            AlipayTradePrecreateResponse response = AliPayApi.tradePrecreatePayToResponse(
                    aliPayApiConfig.getAliPayClient(), false, model, notifyUrl);
            if (response.isSuccess()) {
                // qrCode 就是给前端生成二维码的内容
                return PrepayResponse.builder().success(true).payUrl(response.getQrCode()).build();
            }
            return PrepayResponse.builder()
                    .success(false).code(response.getCode()).msg(response.getMsg()).build();
        } catch (AlipayApiException e) {
            log.error("支付宝预下单失败，订单id：{}", orderNo, e);
            throw new CommonException("支付宝预下单失败", e);
        }
    }

    @Override
    public PayStatusResponse queryPayOrderStatus(String payOrderNo) {
        AlipayTradeQueryModel model = new AlipayTradeQueryModel();
        model.setOutTradeNo(payOrderNo);
        AlipayTradeQueryResponse response;
        try {
            response = AliPayApi.tradeQueryToResponse(aliPayApiConfig.getAliPayClient(), false, model);
        } catch (AlipayApiException e) {
            log.error("支付宝查询支付单状态失败，订单id：{}", payOrderNo, e);
            throw new CommonException("支付宝查询支付单状态失败", e);
        }
        if (!response.isSuccess()) {
            return PayStatusResponse.builder()
                    .success(false).code(response.getCode()).msg(response.getMsg()).build();
        }
        // 支付宝 SDK 的这个字段是 java.util.Date（老项目用的 easysdk 返回 String，别照抄）；
        // 交易刚创建还没支付时可能为 null，用当前时间兜底（与老实现一致）
        Date sendPayDate = response.getSendPayDate();
        LocalDateTime successTime = sendPayDate == null
                ? LocalDateTime.now()
                : LocalDateTime.ofInstant(sendPayDate.toInstant(), ZoneId.systemDefault());
        return PayStatusResponse.builder()
                .success(true)
                // 老实现直接 valueOf(tradeStatus)，遇到新状态字面量会抛 IllegalArgumentException，这里兜底为"待支付"
                .payStatus(parsePayStatus(response.getTradeStatus()))
                .payOrderNo(response.getOutTradeNo())
                .totalAmount(yuan2fen(response.getTotalAmount()))
                .successTime(successTime)
                .build();
    }

    @Override
    public RefundResponse refundOrder(String payOrderNo, String refundOrderNo,
                                      Integer refundAmount, Integer totalAmount) {
        AlipayTradeRefundModel model = new AlipayTradeRefundModel();
        model.setOutTradeNo(payOrderNo);
        // 同一个支付单的多次退款靠 out_request_no 区分，必须带上
        model.setOutRequestNo(refundOrderNo);
        model.setRefundAmount(fen2yuan(refundAmount));

        AlipayTradeRefundResponse response;
        try {
            response = AliPayApi.tradeRefundToResponse(aliPayApiConfig.getAliPayClient(), false, model);
        } catch (AlipayApiException e) {
            log.error("支付宝申请退款失败，订单id：{}，退款订单id：{}", payOrderNo, refundOrderNo, e);
            throw new CommonException("支付宝申请退款失败", e);
        }
        if (!response.isSuccess()) {
            return RefundResponse.builder()
                    .success(false).code(response.getSubCode()).msg(response.getSubMsg()).build();
        }
        return RefundResponse.builder()
                .success(true)
                // fund_change=Y 表示资金已变动（真正退成功）；退款明细里才有渠道与实退金额
                .status("Y".equals(response.getFundChange())
                        ? RefundStatus.SUCCESS.getValue() : RefundStatus.UN_KNOWN.getValue())
                .channel(firstChannel(response.getRefundDetailItemList()))
                .amount(firstAmount(response.getRefundDetailItemList()))
                .build();
    }

    @Override
    public RefundResponse queryRefundStatus(String orderNo, String refundOrderNo) {
        AlipayTradeFastpayRefundQueryModel model = new AlipayTradeFastpayRefundQueryModel();
        model.setOutTradeNo(orderNo);
        model.setOutRequestNo(refundOrderNo);

        AlipayTradeFastpayRefundQueryResponse response;
        try {
            response = AliPayApi.tradeRefundQueryToResponse(aliPayApiConfig.getAliPayClient(), false, model);
        } catch (AlipayApiException e) {
            log.error("支付宝查询退款单状态失败，订单id：{}，退款订单id：{}", orderNo, refundOrderNo, e);
            throw new CommonException("支付宝查询退款单状态失败", e);
        }
        // ⚠️ 老实现在这里把判断写反了（ResponseChecker.success 为真时反而返回失败），
        //    导致"退款成功"永远查不出来、定时对账一直认为退款失败。这里修正为：成功才解析。
        if (!response.isSuccess()) {
            return RefundResponse.builder()
                    .success(false).code(response.getCode()).msg(response.getMsg()).build();
        }
        boolean refundSuccess = "REFUND_SUCCESS".equals(response.getRefundStatus());
        return RefundResponse.builder()
                .success(true)
                .status(refundSuccess ? RefundStatus.SUCCESS.getValue() : RefundStatus.UN_KNOWN.getValue())
                .channel(refundSuccess ? firstChannel(response.getRefundDetailItemList()) : null)
                .amount(refundSuccess ? firstAmount(response.getRefundDetailItemList()) : 0)
                .build();
    }

    /**
     * 支付宝状态字面量 → 统一支付状态。
     */
    private Integer parsePayStatus(String tradeStatus) {
        if (StringUtils.isBlank(tradeStatus)) {
            return PayStatus.WAIT_BUYER_PAY.getValue();
        }
        try {
            return PayStatus.valueOf(tradeStatus).getValue();
        } catch (IllegalArgumentException e) {
            log.warn("支付宝返回了未知的交易状态：{}，按待支付处理", tradeStatus);
            return PayStatus.WAIT_BUYER_PAY.getValue();
        }
    }

    private String firstChannel(List<TradeFundBill> bills) {
        return CollUtils.isEmpty(bills) ? null : bills.get(0).getFundChannel();
    }

    private Integer firstAmount(List<TradeFundBill> bills) {
        return CollUtils.isEmpty(bills) ? null : yuan2fen(bills.get(0).getAmount());
    }

    /** 分 → 元字符串（精确两位小数） */
    private static String fen2yuan(Integer amount) {
        return BigDecimal.valueOf(amount == null ? 0 : amount)
                .movePointLeft(2).setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    /** 元字符串 → 分 */
    private static Integer yuan2fen(String amount) {
        if (StringUtils.isBlank(amount)) {
            return 0;
        }
        return new BigDecimal(amount).movePointRight(2).setScale(0, RoundingMode.HALF_UP).intValueExact();
    }
}
