package com.tjxt.payservice.Controller;

import com.tjxt.paydomain.Model.Dto.RefundApplyDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.payservice.Model.Dto.RefundApplyFormDTO;
import com.tjxt.payservice.Service.IRefundOrderService;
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
 * 退款订单 前端控制器
 * </p>
 *
 * <p>迁移自老项目 {@code com.tianji.pay.controller.RefundOrderController}，
 * 路径加 {@code /v2} 前缀、注解换成 springdoc。</p>
 *
 * <p>{@code queryRefundResult} 在查不到退款单时会返回 {@code null}：这是与老代码一致的
 * 语义（proto/gRPC 侧约定 {@code status=0} 表示"无有效结果"，客户端降级为 null），
 * 不要在这里改成抛异常，否则会破坏调用方的降级判定。</p>
 */
@Tag(name = "支付相关接口")
@RestController
@RequestMapping("/v2/refund-orders")
@RequiredArgsConstructor
public class RefundOrderController {

    private final IRefundOrderService refundOrderService;

    /**
     * 申请退款。
     * @param refundApplyDTO 调用方传入的退款apply表单数据
     * @return 退款结果
     */
    @PostMapping
    @Operation(summary = "申请退款接口")
    public RefundResultDTO applyRefund(@Valid @RequestBody RefundApplyFormDTO refundApplyDTO) {
        return refundOrderService.applyRefund(toRefundApplyDTO(refundApplyDTO));
    }

    /**
     * 查询退款结果。
     * @param bizRefundOrderId 业务端退款的子订单id
     * @return 退款结果
     */
    @GetMapping("{bizRefundOrderId}/status")
    @Operation(summary = "查询退款结果")
    public RefundResultDTO queryRefundResult(
            @Parameter(description = "业务端退款的子订单id", example = "1")
            @PathVariable("bizRefundOrderId") Long bizRefundOrderId) {
        return refundOrderService.queryRefundResult(bizRefundOrderId);
    }

    /*
     * 老项目里还有一个「查询退款详情」的接口，但它是被注释掉的（未对外暴露），
     * 本次同样不暴露：Service 层的 IRefundOrderService#queryRefundDetail 仍然保留该能力，
     * 需要时放开下面的映射即可。
     *
     * @GetMapping("{bizRefundOrderId}/detail")
     * @Operation(summary = "查询退款详情")
     * public RefundResultDTO queryRefundDetail(@PathVariable("bizRefundOrderId") Long bizRefundOrderId) {
     *     return refundOrderService.queryRefundDetail(bizRefundOrderId);
     * }
     */

    /**
     * HTTP 表单 → domain DTO。
     */
    private RefundApplyDTO toRefundApplyDTO(RefundApplyFormDTO form) {
        return RefundApplyDTO.builder()
                .bizOrderNo(form.getBizOrderNo())
                .bizRefundOrderNo(form.getBizRefundOrderNo())
                .refundAmount(form.getRefundAmount())
                .build();
    }
}
