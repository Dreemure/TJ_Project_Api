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
 * 支付单 HTTP 接口，提供扫码支付、小程序支付及查询。
 * <p>用户身份取自网关上下文，支付凭据不写入日志。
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
     * @param payApplyDTO 调用方传入的支付apply表单数据
     * @return 生成或查询得到的apply支付订单文本
     */
    @PostMapping
    @Operation(summary = "扫码支付申请支付单，返回支付url地址，用于生产二维码")
    public String applyPayOrder(@Valid @RequestBody PayApplyFormDTO payApplyDTO) {
        return payOrderService.applyPayOrder(toPayApplyDTO(payApplyDTO));
    }

    /**
     * 根据业务端订单id查询支付结果。
     * @param bizOrderId 业务订单id
     * @return 支付结果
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
     * <p>表单中的 {@code openId} 由小程序 BFF 从登录账号读取。Java 服务返回
     * {@code prepayId} 和二次签名参数，BFF 组装 {@code package} 后交给小程序调起支付。</p>
     * @param form 提交的miniapp支付表单信息
     * @return prepay响应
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
