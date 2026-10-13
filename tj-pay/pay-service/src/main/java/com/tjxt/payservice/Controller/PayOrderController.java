package com.tjxt.payservice.Controller;

import com.tjxt.paydomain.Model.Dto.PayApplyDTO;
import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.payservice.Model.Dto.MiniAppPayFormDTO;
import com.tjxt.payservice.Model.Dto.PayApplyFormDTO;
import com.tjxt.payservice.Service.IPayOrderService;
import com.tjxt.payservice.Third.Model.PrepayResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * <p>
 * 支付订单 前端控制器
 * </p>
 *
 * <p>迁移自老项目 {@code com.tianji.pay.controller.PayOrderController}。
 * 路径加 {@code /v2} 前缀（本项目约定：网关 {@code Path=/pay/**} 且全局 {@code StripPrefix=1}，
 * 因此外部访问 {@code /pay/v2/pay-orders} 会落到本类的 {@code /v2/pay-orders}）；
 * springfox {@code @Api/@ApiOperation/@ApiParam} 换成 springdoc {@code @Tag/@Operation/@Parameter}。</p>
 *
 * <p><b>返回裸类型</b>：项目里的 {@code WrapperResponseBodyAdvice} 会在"请求来自网关"时
 * 自动包成 {@code R<T>}，所以这里不手写 {@code R}，保持与老接口的 JSON 结构一致。</p>
 *
 * <p><b>入参用 pay-service 自己的 {@code PayApplyFormDTO}</b>（而不是 pay-domain 的
 * {@code PayApplyDTO}）：后者只有 Lombok {@code @Builder}（仅全参构造、无无参构造），
 * 作为 {@code @RequestBody} 绑定依赖消息转换器的实现细节；按 tj-user/tj-message 的
 * 既有约定在本模块声明 HTTP 表单，再显式转换成 domain DTO，稳定且可加校验。</p>
 */
@Tag(name = "支付相关接口")
@RestController
@RequestMapping("/v2/pay-orders")
@RequiredArgsConstructor
public class PayOrderController {

    private final IPayOrderService payOrderService;

    /**
     * 扫码支付：申请支付单并返回支付链接（前端据此生成二维码）。
     *
     * <p>老代码在这里校验 {@code payType} 必须是扫码（NATIVE）；该校验已<b>下沉到
     * {@code IPayOrderService#applyPayOrder}</b>，原因见那里的注释（新增的 gRPC 入口
     * 不经过 Controller，校验放这里就会漏掉）。本接口的行为与老代码完全一致。</p>
     */
    @PostMapping
    @Operation(summary = "扫码支付申请支付单，返回支付url地址，用于生产二维码")
    public String applyPayOrder(@Valid @RequestBody PayApplyFormDTO payApplyDTO) {
        return payOrderService.applyPayOrder(toPayApplyDTO(payApplyDTO));
    }

    /**
     * 根据业务端订单id查询支付结果。
     */
    @GetMapping("/{bizOrderId}/status")
    @Operation(summary = "根据业务端订单id查询支付结果")
    public PayResultDTO queryPayResult(
            @Parameter(description = "业务订单id", example = "1") @PathVariable("bizOrderId") Long bizOrderId
    ) {
        return payOrderService.queryPayResult(bizOrderId);
    }

    /**
     * HTTP 表单 → domain DTO。显式逐字段映射，避免用反射拷贝时把表单字段"意外"带进领域对象。
     */
    private PayApplyDTO toPayApplyDTO(PayApplyFormDTO form) {
        return PayApplyDTO.builder()
                .bizOrderNo(form.getBizOrderNo())
                .bizUserId(form.getBizUserId())
                .amount(form.getAmount())
                .payChannelCode(form.getPayChannelCode())
                .payType(form.getPayType())
                .orderInfo(form.getOrderInfo())
                .build();
    }

    /**
     * 小程序支付：申请支付单并返回调起支付面板所需的参数。
     *
     * <p>与上面的扫码支付接口是**两条独立路径**（见 {@code IPayOrderService#applyMiniAppPayOrder}），
     * 本接口只服务小程序端，不影响管理端/用户端既有的扫码支付流程。</p>
     *
     * <p>返回的是二次签名后的参数，前端整组交给 {@code uni.requestPayment}：
     * {@code { prepayId, nonceStr, timeStamp, signType, paySign }}。</p>
     *
     * <p><b>调用前必须先有 openid</b>：它来自微信登录的 {@code code2session}。
     * 当前后端尚未落库 openid（user 表缺字段），所以真正调通前需先补齐登录链路 ——
     * 详见 {@code docs/miniapp-login.md}。在此之前调用会返回**说明原因的**业务错误，
     * 而不是一个模糊的失败。</p>
     */
    @PostMapping("/mini-app")
    @Operation(summary = "小程序支付：申请支付单，返回调起支付所需参数")
    public PrepayResponse applyMiniAppPayOrder(@Valid @RequestBody MiniAppPayFormDTO form) {
        return payOrderService.applyMiniAppPayOrder(toPayApplyDTO(form), form.getOpenId());
    }

    /** 小程序表单 → domain DTO（与 {@link #toPayApplyDTO} 同样的显式映射，只是来源表单不同） */
    private PayApplyDTO toPayApplyDTO(MiniAppPayFormDTO form) {
        return PayApplyDTO.builder()
                .bizOrderNo(form.getBizOrderNo())
                .bizUserId(form.getBizUserId())
                .amount(form.getAmount())
                .payChannelCode(form.getPayChannelCode())
                .payType(form.getPayType())
                .orderInfo(form.getOrderInfo())
                .build();
    }
}
