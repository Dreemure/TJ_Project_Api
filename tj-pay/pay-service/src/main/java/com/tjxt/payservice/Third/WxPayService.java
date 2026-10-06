package com.tjxt.payservice.Third;

import com.ijpay.core.kit.WxPayKit;
import com.ijpay.wxpay.WxPayApi;
import com.tjxt.paydomain.Constants.PayConstants;
import com.tjxt.payservice.Third.Config.PayProperties;
import com.tjxt.payservice.Third.Model.PayStatus;
import com.tjxt.payservice.Third.Model.PayStatusResponse;
import com.tjxt.payservice.Third.Model.PrepayResponse;
import com.tjxt.payservice.Third.Model.RefundResponse;
import com.tjxt.payservice.Third.Model.RefundStatus;
import com.tjxt.tjcommon.Exceptions.CommonException;
import com.tjxt.tjcommon.Utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.TreeMap;

/**
 * 微信支付渠道实现（基于 <b>IJPay 2.8.4 的 V2 统一下单 API</b>）。
 *
 * <p><b>为什么用 V2 而不是老项目的 V3</b>：
 * 老项目是手写 V3 HTTP（{@code wechatpay-apache-httpclient} + 自己拼 JSON），
 * 而 IJPay 的 V3 低层方法（{@code WxPayApi.v3/v3Execution}）参数多达十余个且顺序无法从 jar 中稳定确认，
 * 写错只会在运行期暴露。V2 的 {@code pushOrder(boolean, Map)} 入参是纯 Map、响应是 XML，
 * 语义明确、可用 {@code WxPayKit.xmlToMap} 解析，且本项目 {@code tj-common} 的
 * {@code SignUtils} 本就支持 V2 验签 —— 与本项目现有资产一致。</p>
 *
 * <p><b>V2 的一个硬约束</b>：<b>退款接口必须携带商户 API 证书</b>（{@code apiclient_cert.p12}），
 * 下单与查单不需要。所以缺证书时这里直接抛出可读的业务异常，而不是发一个必然失败的请求。
 * 将来若要升级到 V3，只需替换本类内部实现与 {@code PayConfig} 的微信配置，{@link IPayService} 不变。</p>
 */
@Slf4j
@Service(PayConstants.WX_CHANNEL_CODE)
@RequiredArgsConstructor
public class WxPayService implements IPayService {

    /** 微信 V2 返回的时间格式：yyyyMMddHHmmss */
    private static final DateTimeFormatter WX_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final PayProperties payProperties;

    @Override
    public PrepayResponse createPrepayOrder(String title, String orderNo, Integer amount) {
        String notifyUrl = payProperties.getNotifyHost() + "/notify/" + PayConstants.WX_CHANNEL_CODE;

        Map<String, String> params = baseParams();
        params.put("body", title);
        params.put("out_trade_no", orderNo);
        params.put("total_fee", String.valueOf(amount));
        // V2 必填项（不参与校验，但缺失会被拒）
        params.put("spbill_create_ip", payProperties.getWechatSpbillCreateIp());
        params.put("notify_url", notifyUrl);
        params.put("trade_type", payProperties.getWechatTradeType());

        // 签名（MD5/HMAC-SHA256）由 IJPay 内部按 WxPayApiConfigKit 里的 APIv2 密钥完成
        Map<String, String> result = execute(() -> WxPayApi.pushOrder(false, params), "微信预下单");
        if (isBizSuccess(result)) {
            String codeUrl = result.get("code_url");
            if (StringUtils.isNotBlank(codeUrl)) {
                return PrepayResponse.builder().success(true).payUrl(codeUrl).build();
            }
        }
        return PrepayResponse.builder()
                .success(false)
                .code(bizCode(result))
                .msg(result.get("return_msg"))
                .detail(result.get("err_code_des"))
                .build();
    }

    @Override
    public PayStatusResponse queryPayOrderStatus(String payOrderNo) {
        Map<String, String> params = baseParams();
        params.put("out_trade_no", payOrderNo);

        Map<String, String> result = execute(() -> WxPayApi.orderQuery(false, params), "微信查询支付单状态");
        if (!isBizSuccess(result)) {
            return PayStatusResponse.builder()
                    .success(false)
                    .code(bizCode(result))
                    .msg(StringUtils.isBlank(result.get("err_code_des"))
                            ? result.get("return_msg") : result.get("err_code_des"))
                    .build();
        }
        String timeEnd = result.get("time_end");
        return PayStatusResponse.builder()
                .success(true)
                .payOrderNo(payOrderNo)
                .payStatus(parsePayStatus(result.get("trade_state")))
                .msg(result.get("trade_state_desc"))
                .totalAmount(parseInt(result.get("total_fee")))
                .successTime(StringUtils.isBlank(timeEnd) ? LocalDateTime.now() : LocalDateTime.parse(timeEnd, WX_TIME))
                .build();
    }

    @Override
    public RefundResponse refundOrder(String payOrderNo, String refundOrderNo,
                                      Integer refundAmount, Integer totalAmount) {
        // 退款必须带商户证书，缺了就直接报清楚，别让用户等到渠道返回一个看不懂的错误码
        String certPath = requireCertPath();

        Map<String, String> params = baseParams();
        params.put("out_trade_no", payOrderNo);
        params.put("out_refund_no", refundOrderNo);
        params.put("total_fee", String.valueOf(totalAmount));
        params.put("refund_fee", String.valueOf(refundAmount));

        Map<String, String> result = execute(
                () -> WxPayApi.orderRefund(false, params, certPath, certPassword()), "微信申请退款");
        if (!isBizSuccess(result)) {
            return RefundResponse.builder()
                    .success(false).code(bizCode(result)).msg(result.get("err_code_des")).build();
        }
        return RefundResponse.builder()
                .success(true)
                .channel(result.get("refund_channel"))
                .status(parseRefundStatus(result.get("result_code")))
                .amount(parseInt(result.get("refund_fee")))
                .build();
    }

    @Override
    public RefundResponse queryRefundStatus(String orderNo, String refundOrderNo) {
        Map<String, String> params = baseParams();
        params.put("out_refund_no", refundOrderNo);

        Map<String, String> result = execute(() -> WxPayApi.orderRefundQuery(false, params), "微信查询退款单状态");
        if (!isBizSuccess(result)) {
            return RefundResponse.builder()
                    .success(false).code(bizCode(result)).msg(result.get("err_code_des")).build();
        }
        // 退款查询返回的是 refund_status_$n 系列字段；本项目一笔支付单最多一次退款，取 $0 即可
        return RefundResponse.builder()
                .success(true)
                .channel(result.get("refund_channel_$0"))
                .status(parseRefundStatus(result.get("refund_status_$0")))
                .amount(parseInt(result.get("refund_fee_$0")))
                .build();
    }

    // ==================== 内部工具 ====================

    /** 公共参数：appid / mch_id / 随机串（签名由 IJPay 补） */
    private Map<String, String> baseParams() {
        Map<String, String> params = new TreeMap<>();
        params.put("appid", payProperties.getWechatAppId());
        params.put("mch_id", payProperties.getWechatMchId());
        params.put("nonce_str", WxPayKit.generateStr());
        return params;
    }

    /** 调渠道并解析 XML；网络异常统一包成业务异常 */
    private Map<String, String> execute(XmlCall call, String action) {
        String xml;
        try {
            xml = call.invoke();
        } catch (Exception e) {
            log.error("{}失败", action, e);
            throw new CommonException(action + "失败", e);
        }
        if (StringUtils.isBlank(xml)) {
            throw new CommonException(action + "失败：渠道无响应");
        }
        Map<String, String> map = WxPayKit.xmlToMap(xml);
        log.debug("{}响应：{}", action, map);
        return map;
    }

    private String requireCertPath() {
        String certPath = payProperties.getWechatCertPath();
        if (StringUtils.isBlank(certPath)) {
            throw new CommonException(
                    "微信退款需要商户 API 证书：请配置 tj.pay.wechat-cert-path（apiclient_cert.p12 的路径）");
        }
        return certPath;
    }

    /** 证书密码微信约定为商户号，未单独配置时用它兜底 */
    private String certPassword() {
        return StringUtils.isBlank(payProperties.getWechatCertPassword())
                ? payProperties.getWechatMchId() : payProperties.getWechatCertPassword();
    }

    private boolean isBizSuccess(Map<String, String> result) {
        return "SUCCESS".equals(result.get("return_code")) && "SUCCESS".equals(result.get("result_code"));
    }

    private String bizCode(Map<String, String> result) {
        String errCode = result.get("err_code");
        return StringUtils.isBlank(errCode) ? result.get("return_code") : errCode;
    }

    private Integer parseInt(String value) {
        return StringUtils.isBlank(value) ? 0 : Integer.valueOf(value.trim());
    }

    /**
     * 微信交易状态 → 统一支付状态。
     * <p>取值见微信文档：SUCCESS/REFUND/NOTPAY/CLOSED/REVOKED/USERPAYING/PAYERROR。</p>
     */
    private Integer parsePayStatus(String tradeState) {
        if (tradeState == null) {
            return PayStatus.WAIT_BUYER_PAY.getValue();
        }
        return switch (tradeState) {
            case "SUCCESS" -> PayStatus.TRADE_SUCCESS.getValue();
            case "REFUND", "CLOSED", "REVOKED", "PAYERROR" -> PayStatus.TRADE_CLOSED.getValue();
            default -> PayStatus.WAIT_BUYER_PAY.getValue();
        };
    }

    /**
     * 退款状态字面量 → 统一退款状态。
     * <p>退款申请返回的是 result_code（SUCCESS=受理成功，不代表到账）；
     * 退款查询返回的是 refund_status_$n（SUCCESS/PROCESSING/CHANGE/REFUNDCLOSE）。</p>
     */
    private Integer parseRefundStatus(String status) {
        if (status == null) {
            return RefundStatus.UN_KNOWN.getValue();
        }
        return switch (status) {
            case "SUCCESS" -> RefundStatus.SUCCESS.getValue();
            case "PROCESSING" -> RefundStatus.UN_KNOWN.getValue();
            case "CHANGE", "REFUNDCLOSE" -> RefundStatus.FAILED.getValue();
            // result_code=FAIL 时也会走到这里
            default -> RefundStatus.FAILED.getValue();
        };
    }

    /** 便于用 lambda 包住会抛异常的渠道调用 */
    @FunctionalInterface
    private interface XmlCall {
        String invoke();
    }
}
