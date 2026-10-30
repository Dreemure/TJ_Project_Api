package com.tjxt.payservice.Service.Impl;

import com.alipay.api.AlipayApiException;
import com.alipay.api.internal.util.AlipaySignature;
import com.ijpay.core.enums.SignType;
import com.ijpay.core.kit.WxPayKit;
import com.tjxt.payservice.Model.Dto.WxNotifyData;
import com.tjxt.payservice.Service.IPayNotifyVerifier;
import com.tjxt.payservice.Third.Config.PayProperties;
import com.tjxt.payservice.Third.Model.RefundStatus;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.CommonException;
import com.tjxt.tjcommon.Utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;

/**
 * 第三方回调验签/解析的实现（IJPay 2.8.4，微信走 V2、支付宝走 RsaCheckV1）。
 *
 * <p><b>为什么放在业务模块而不是 {@code Third/}</b>：它是 {@link INotifyService} 的依赖端口，
 * 与第三方渠道实现解耦（渠道实现只关心"下单/查单/退款"）；放这里也避免与第三方层并行开发时改同一批文件。
 * 用到的凭据一律从 {@link PayProperties} 取，不硬编码。</p>
 *
 * <h3>安全立场：fail-closed</h3>
 * <p>验签缺失/失败/报文无法解析，一律<b>抛异常</b>（由 Controller 应答"失败"，渠道会按自己的策略重推），
 * <b>绝不</b>返回一个"看起来正常"的结果。资金链路上"宁可不处理，也不能处理伪造请求"。</p>
 *
 * <h3>三个实现细节（都是踩过坑的地方）</h3>
 * <ol>
 *   <li>IJPay 的 {@code WxPayKit.verifyNotify} 内部会 {@code params.get("sign").equals(...)}，
 *       <b>通知里没有 sign 时会 NPE</b>，所以先判空再验签。</li>
 *   <li>{@code WxPayKit.createSign} 会<b>就地删除</b>入参 Map 里的 {@code sign} 键，
 *       因此验签传副本，保留原始报文用于日志。</li>
 *   <li>微信 V2 的<b>退款通知</b>明细在加密字段 {@code req_info} 里：
 *       用 {@code WxPayKit.decryptData(reqInfo, apiKey)}（= AES-256-ECB，密钥为
 *       {@code md5(apiKey).toLowerCase()}）解出内层 XML，再取 {@code out_refund_no}/{@code refund_status}。
 *       支付通知则没有这一层。</li>
 * </ol>
 *
 * <h3>时间格式</h3>
 * <p>支付通知的 {@code time_end} 是 {@code yyyyMMddHHmmss}，退款通知解密后的 {@code success_time}
 * 是 {@code yyyy-MM-dd HH:mm:ss}；两者都做兼容解析，解析不出来交给业务层兜底为当前时间
 * （该字段只用于回填 {@code pay_success_time}，不参与幂等或金额判定）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayNotifyVerifier implements IPayNotifyVerifier {

    /** 微信 V2 支付通知的 time_end 格式 */
    private static final DateTimeFormatter WX_TIME_COMPACT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    /** 微信 V2 退款通知解密后的 success_time 格式 */
    private static final DateTimeFormatter WX_TIME_LOOSE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 微信 V2 默认签名算法（IJPay 的 {@code WxPayApiConfig} 未指定时也是 MD5，与 Third 层一致） */
    private static final SignType DEFAULT_WX_SIGN_TYPE = SignType.MD5;

    /** 支付宝签名算法兜底值，与 {@code PayProperties#alipaySignType} 的默认值保持一致 */
    private static final String DEFAULT_ALI_SIGN_TYPE = "RSA2";

    /** 支付宝异步通知的字符集，固定 UTF-8（与 Third 层初始化 AlipayClient 时一致） */
    private static final String ALI_CHARSET = "UTF-8";

    /** 支付通知里表示"支付成功"的事件名（沿用老项目 V3 的叫法，仅用于日志检索） */
    private static final String EVENT_PAY_SUCCESS = "TRANSACTION.SUCCESS";

    private final PayProperties payProperties;

    @Override
    public WxNotifyData parseWxPayNotify(String body) {
        Map<String, String> params = xmlToMap(body, "微信支付通知");

        // 1.渠道侧没成功：这不是我们要处理的通知，返回 null（业务层会正常应答"成功"，避免无意义重推）
        if (!isWxSuccess(params)) {
            log.warn("微信支付通知不是成功结果，忽略：return_code={}, result_code={}, err_code={}, err_code_des={}",
                    params.get("return_code"), params.get("result_code"),
                    params.get("err_code"), params.get("err_code_des"));
            return null;
        }

        // 2.验签 + 3.商户一致性校验（验签失败抛异常）
        verifyWxNotify(params, "微信支付通知");
        checkWxMerchant(params, "微信支付通知");

        // 4.解析业务字段
        return WxNotifyData.builder()
                .eventType(EVENT_PAY_SUCCESS)
                .payOrderNo(toLong(params.get("out_trade_no")))
                .amount(toInteger(params.get("total_fee")))
                .successTime(parseWxTime(params.get("time_end")))
                .raw(body)
                .build();
    }

    @Override
    public WxNotifyData parseWxRefundNotify(String body) {
        Map<String, String> params = xmlToMap(body, "微信退款通知");

        // 1.渠道侧没成功：忽略（同上）
        if (!isWxSuccess(params)) {
            log.warn("微信退款通知不是成功结果，忽略：return_code={}, result_code={}, err_code={}, err_code_des={}",
                    params.get("return_code"), params.get("result_code"),
                    params.get("err_code"), params.get("err_code_des"));
            return null;
        }

        // 2.验签 + 3.商户一致性校验
        verifyWxNotify(params, "微信退款通知");
        checkWxMerchant(params, "微信退款通知");

        // 4.解密退款明细：V2 的明细全在 req_info 里，且是 AES 加密的
        String reqInfo = params.get("req_info");
        if (StringUtils.isBlank(reqInfo)) {
            log.error("微信退款通知缺少 req_info 字段");
            throw new BadRequestException("微信退款通知缺少 req_info");
        }
        String plainReqInfo;
        try {
            // 密钥 = md5(apiKey).toLowerCase()，由 IJPay 内部完成，不要自己拼
            plainReqInfo = WxPayKit.decryptData(reqInfo, payProperties.getWechatApiKey());
        } catch (Exception e) {
            // 解密失败通常意味着 apiKey 配错（或通知被伪造），必须拒绝而不是当成功
            log.error("微信退款通知 req_info 解密失败，请检查 tj.pay.wechat-api-key 是否与商户平台一致", e);
            throw new BadRequestException("微信退款通知解密失败");
        }
        Map<String, String> data = xmlToMap(plainReqInfo, "微信退款通知明细");

        String refundStatus = data.get("refund_status");
        return WxNotifyData.builder()
                .eventType(refundStatus)
                .payOrderNo(toLong(data.get("out_trade_no")))
                .refundOrderNo(toLong(data.get("out_refund_no")))
                .amount(toInteger(data.get("refund_fee")))
                .successTime(parseWxTime(data.get("success_time")))
                .refundStatus(toRefundStatus(refundStatus))
                // raw 用解密后的明细：出问题时要看到底是哪个退款单、什么状态
                .raw(plainReqInfo)
                .build();
    }

    @Override
    public boolean verifyAliPayNotify(Map<String, String> params) {
        String publicKey = payProperties.getAlipayPublicKey();
        if (StringUtils.isBlank(publicKey)) {
            // 没配公钥就无法验签：宁可不处理（fail-closed），也绝不能把未验签的通知当成功
            throw new CommonException("未配置 tj.pay.alipay-public-key，无法校验支付宝通知签名");
        }
        // 通知里会带 sign_type，优先用它（防止与本服务配置不一致时验签行为跑偏）
        String signType = StringUtils.isNotBlank(params.get("sign_type"))
                ? params.get("sign_type")
                : (StringUtils.isNotBlank(payProperties.getAlipaySignType())
                        ? payProperties.getAlipaySignType() : DEFAULT_ALI_SIGN_TYPE);

        boolean valid;
        try {
            valid = AlipaySignature.rsaCheckV1(params, publicKey, ALI_CHARSET, signType);
        } catch (AlipayApiException e) {
            log.error("支付宝通知验签过程异常，signType={}", signType, e);
            throw new CommonException("支付宝通知验签异常", e);
        }
        if (!valid) {
            log.error("支付宝通知验签失败，out_trade_no={}，trade_status={}",
                    params.get("out_trade_no"), params.get("trade_status"));
            return false;
        }
        // 商户一致性：签名合法但不属于本应用的通知（例如同公钥多应用）也拒绝
        String appId = payProperties.getAlipayAppId();
        String notifyAppId = params.get("app_id");
        if (StringUtils.isNotBlank(appId) && StringUtils.isNotBlank(notifyAppId) && !appId.equals(notifyAppId)) {
            log.error("支付宝通知的 app_id 与本服务配置不一致，通知 app_id={}，本服务 appId={}", notifyAppId, appId);
            return false;
        }
        return true;
    }

    /* ==================== 内部工具 ==================== */

    /**
     * XML → Map（微信 V2 的通知体是 XML）。
     * <p>解析失败一律抛异常：报文不合法时无法验签，也就无从判断可信性。</p>
     */
    private Map<String, String> xmlToMap(String xml, String scene) {
        if (StringUtils.isBlank(xml)) {
            log.error("{}的报文为空", scene);
            throw new BadRequestException(scene + "的报文为空");
        }
        Map<String, String> map;
        try {
            map = WxPayKit.xmlToMap(xml);
        } catch (Exception e) {
            log.error("{}报文解析失败：{}", scene, xml, e);
            throw new BadRequestException(scene + "的报文解析失败");
        }
        if (map == null || map.isEmpty()) {
            log.error("{}报文解析结果为空：{}", scene, xml);
            throw new BadRequestException(scene + "的报文解析失败");
        }
        return map;
    }

    /**
     * 微信 V2 通知是否表示"渠道侧已成功处理"。
     * <p>支付通知与退款通知都有 return_code；支付通知还带 result_code。</p>
     */
    private boolean isWxSuccess(Map<String, String> params) {
        if (!"SUCCESS".equals(params.get("return_code"))) {
            return false;
        }
        // 退款通知只有 return_code，没有 result_code，缺省视为成功
        String resultCode = params.get("result_code");
        return resultCode == null || "SUCCESS".equals(resultCode);
    }

    /**
     * 微信 V2 验签。
     *
     * <p>注意两点（见类注释）：{@code sign} 缺失时 IJPay 会 NPE，先判空；
     * {@code createSign} 会就地删掉入参里的 sign，所以传副本。</p>
     */
    private void verifyWxNotify(Map<String, String> params, String scene) {
        String apiKey = payProperties.getWechatApiKey();
        if (StringUtils.isBlank(apiKey)) {
            throw new CommonException("未配置 tj.pay.wechat-api-key，无法校验微信通知签名");
        }
        String sign = params.get("sign");
        if (StringUtils.isBlank(sign)) {
            log.error("{}缺少 sign 字段，无法验签：{}", scene, params);
            throw new BadRequestException(scene + "缺少 sign 字段");
        }
        boolean valid;
        try {
            valid = WxPayKit.verifyNotify(new HashMap<>(params), apiKey, resolveWxSignType(params));
        } catch (Exception e) {
            log.error("{}验签过程异常：{}", scene, params, e);
            throw new CommonException(scene + "验签异常", e);
        }
        if (!valid) {
            log.error("{}验签失败：{}", scene, params);
            throw new BadRequestException(scene + "验签失败");
        }
    }

    /**
     * 取微信签名算法：通知里带 {@code sign_type} 就用它（微信线上值为 {@code HMAC-SHA256}），
     * 否则用 IJPay/Third 层的默认值 {@code MD5}。
     */
    private SignType resolveWxSignType(Map<String, String> params) {
        String signType = params.get("sign_type");
        if (StringUtils.isBlank(signType)) {
            return DEFAULT_WX_SIGN_TYPE;
        }
        if ("HMAC-SHA256".equalsIgnoreCase(signType) || "HMACSHA256".equalsIgnoreCase(signType)) {
            return SignType.HMACSHA256;
        }
        if ("MD5".equalsIgnoreCase(signType)) {
            return SignType.MD5;
        }
        log.warn("微信通知返回了未知的 sign_type={}，按 MD5 处理", signType);
        return DEFAULT_WX_SIGN_TYPE;
    }

    /**
     * 商户一致性校验：签名合法但不属于本商户的通知同样拒绝。
     * <p>本服务配置为空时跳过（本地/联调环境可能只配了 key），配置了就按严格比对。</p>
     */
    private void checkWxMerchant(Map<String, String> params, String scene) {
        String appId = payProperties.getWechatAppId();
        String notifyAppId = params.get("appid");
        if (StringUtils.isNotBlank(appId) && StringUtils.isNotBlank(notifyAppId) && !appId.equals(notifyAppId)) {
            log.error("{}的 appid 与本服务配置不一致，通知 appid={}，本服务 appId={}", scene, notifyAppId, appId);
            throw new BadRequestException(scene + "的 appid 与本服务不一致");
        }
        String mchId = payProperties.getWechatMchId();
        String notifyMchId = params.get("mch_id");
        if (StringUtils.isNotBlank(mchId) && StringUtils.isNotBlank(notifyMchId) && !mchId.equals(notifyMchId)) {
            log.error("{}的 mch_id 与本服务配置不一致，通知 mch_id={}，本服务 mchId={}", scene, notifyMchId, mchId);
            throw new BadRequestException(scene + "的 mch_id 与本服务不一致");
        }
    }

    /**
     * 微信时间字符串 → LocalDateTime（兼容 {@code yyyyMMddHHmmss} 与 {@code yyyy-MM-dd HH:mm:ss}）。
     *
     * @return 解析失败返回 null（业务层会兜底为当前时间，不让回调因此失败）
     */
    private LocalDateTime parseWxTime(String time) {
        if (StringUtils.isBlank(time)) {
            return null;
        }
        String value = time.trim();
        try {
            return LocalDateTime.parse(value, WX_TIME_COMPACT);
        } catch (DateTimeParseException ignore) {
            // 退款通知用的是带分隔符的格式，继续尝试
        }
        try {
            return LocalDateTime.parse(value, WX_TIME_LOOSE);
        } catch (DateTimeParseException e) {
            log.warn("微信通知时间格式无法识别，交由业务层兜底：{}", value);
            return null;
        }
    }

    /**
     * 微信退款状态字面量 → 统一退款状态。
     *
     * <p>{@code SUCCESS} 成功；{@code CHANGE} 转入代发/退款异常、{@code REFUNDCLOSE} 退款关闭，
     * 都是失败终态；{@code PROCESSING} 与未知值一律按"结果未知"处理 ——
     * <b>绝不能默认成失败</b>，否则会重复退款。</p>
     */
    private RefundStatus toRefundStatus(String refundStatus) {
        if (StringUtils.isBlank(refundStatus)) {
            return RefundStatus.UN_KNOWN;
        }
        return switch (refundStatus) {
            case "SUCCESS" -> RefundStatus.SUCCESS;
            case "CHANGE", "REFUNDCLOSE" -> RefundStatus.FAILED;
            default -> RefundStatus.UN_KNOWN;
        };
    }

    /**
     * 字符串 → Long。微信的 {@code out_trade_no}/{@code out_refund_no} 就是我们生成的雪花 id。
     *
     * @return 空值或非数字返回 null（业务层会按"通知参数非法"处理并让渠道重推）
     */
    private Long toLong(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException e) {
            log.error("微信通知的单号不是数字：{}", value);
            return null;
        }
    }

    /**
     * 字符串 → Integer（金额，单位：分）。V2 的 {@code total_fee}/{@code refund_fee} 本来就是分。
     *
     * @return 空值或非数字返回 null（业务层会按"通知参数非法"处理）
     */
    private Integer toInteger(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            log.error("微信通知的金额不是数字：{}", value);
            return null;
        }
    }
}
