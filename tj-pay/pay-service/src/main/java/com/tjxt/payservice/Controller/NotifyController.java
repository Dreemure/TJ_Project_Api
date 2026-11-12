package com.tjxt.payservice.Controller;

import com.tjxt.paydomain.Constants.PayConstants;
import com.tjxt.payservice.Constants.NotifyConstants;
import com.tjxt.payservice.Service.INotifyService;
import com.tjxt.tjcommon.Utils.StringUtils;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 第三方支付与退款回调入口，同时保留 /notify 和 /v2/notify 路径。
 * <p>微信 V2 成功返回 XML，支付宝返回纯文本 success；处理失败不能应答成功。
 * <p>Controller 读取报文，业务层负责验签、幂等和状态更新。
 */
@Slf4j
@Hidden
@RestController
@RequestMapping({"/notify", "/v2/notify"})
@RequiredArgsConstructor
public class NotifyController {

    private final INotifyService notifyService;

    /**
     * 支付宝支付回调。
     *
     * @param params 支付宝以表单形式 POST 的全部参数（含 sign/sign_type）
     * @return 固定应答 {@code success}
     */
    @PostMapping(PayConstants.ALI_CHANNEL_CODE)
    public ResponseEntity<String> handleAliPayNotify(@RequestParam MultiValueMap<String, String> params) {
        // 1.把多值参数压成单值 Map：老代码对同一 key 的多个值用 "," 拼接，这里保持同一口径
        //    （支付宝通知的字段都是单值，拼接只是与老实现保持等价的兜底）
        Map<String, String> request = new LinkedHashMap<>(params.size());
        params.forEach((key, values) -> request.put(key, StringUtils.join(",", values)));
        // 2.处理通知（验签失败会抛异常，交给全局异常处理器返回失败，让支付宝重推）
        notifyService.handleAliPayNotify(request);
        // 3.应答：支付宝只认纯文本 "success"
        return ResponseEntity.ok(NotifyConstants.ALI_NOTIFY_SUCCESS);
    }

    /**
     * 微信支付回调。
     *
     * @param httpRequest 原始请求（这里只用来读请求体，不把 servlet 类型传给 Service）
     * @return 微信 V2 格式的 XML 应答
     */
    @PostMapping(PayConstants.WX_CHANNEL_CODE)
    public ResponseEntity<String> handleWxPayNotify(HttpServletRequest httpRequest) {
        String body;
        try {
            body = readBody(httpRequest);
        } catch (IOException e) {
            log.error("读取微信支付通知请求体失败", e);
            return wxReplyFail("读取请求体失败");
        }
        if (StringUtils.isBlank(body)) {
            log.error("微信支付通知请求体为空");
            return wxReplyFail("请求体为空");
        }
        try {
            // 验签/解析/幂等/发 MQ 都在 Service 里完成
            notifyService.handleWxPayNotify(body);
        } catch (Exception e) {
            log.error("处理微信支付通知失败", e);
            return wxReplyFail(e.getMessage());
        }
        return wxReplySuccess();
    }

    /**
     * 微信退款结果回调。
     *
     * @param httpRequest 原始请求（只用来读请求体）
     * @return 微信 V2 格式的 XML 应答
     */
    @PostMapping("/refund/" + PayConstants.WX_CHANNEL_CODE)
    public ResponseEntity<String> handleWxPayRefundNotify(HttpServletRequest httpRequest) {
        String body;
        try {
            body = readBody(httpRequest);
        } catch (IOException e) {
            log.error("读取微信退款通知请求体失败", e);
            return wxReplyFail("读取请求体失败");
        }
        if (StringUtils.isBlank(body)) {
            log.error("微信退款通知请求体为空");
            return wxReplyFail("请求体为空");
        }
        try {
            notifyService.handleWxPayRefundNotify(body);
        } catch (Exception e) {
            log.error("处理微信退款通知失败", e);
            return wxReplyFail(e.getMessage());
        }
        return wxReplySuccess();
    }

    /**
     * 把请求体读成字符串。
     *
     * <p><b>为什么不用 {@code @RequestBody String}</b>：本项目把 fastjson2 的
     * {@code FastJsonHttpMessageConverter} 注册成了 Bean，而它的构造器用的是
     * {@code super(MediaType.ALL)} —— 也就是说它<b>声明自己支持任意 Content-Type</b>。
     * 一旦它排在 {@code StringHttpMessageConverter} 前面，就会把微信的 XML 报文
     * 当 JSON 解析并直接报错。直接读输入流与消息转换器的注册顺序无关，
     * 对"第三方回调必须稳"这个场景才是确定的（微信 V2 报文是 UTF-8 XML）。</p>
     */
    private String readBody(HttpServletRequest httpRequest) throws IOException {
        try (InputStream in = httpRequest.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * 微信 V2「处理成功」应答。
     */
    private ResponseEntity<String> wxReplySuccess() {
        return wxReply(NotifyConstants.WX_RETURN_SUCCESS, NotifyConstants.WX_RETURN_MSG_OK);
    }

    /**
     * 微信 V2「处理失败」应答（渠道会按自己的策略重推）。
     * <p>失败原因里的 {@code ]]>} 会提前闭合 CDATA 段，必须切断后再放入。</p>
     */
    private ResponseEntity<String> wxReplyFail(String message) {
        String msg = StringUtils.isBlank(message) ? "处理失败" : message;
        return wxReply(NotifyConstants.WX_RETURN_FAIL,
                msg.replace(NotifyConstants.CDATA_END, "]]]]><![CDATA[>"));
    }

    /**
     * 按微信 V2 协议组装 XML 应答。
     * <p>HTTP 状态固定 200：微信是通过 {@code return_code} 判断处理结果的，
     * 非 200 会被当作传输失败，重推策略更激进（且日志侧不易区分"业务失败"与"网络失败"）。</p>
     */
    private ResponseEntity<String> wxReply(String returnCode, String returnMsg) {
        String body = NotifyConstants.WX_REPLY_TEMPLATE.formatted(returnCode, returnMsg);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_XML)
                .body(body);
    }
}
