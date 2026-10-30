package com.tjxt.tjtrade.Controller;

import com.tjxt.tjtrade.Model.Dto.PayApplyFormDTO;
import com.tjxt.tjtrade.Model.Vo.PayChannelVO;
import com.tjxt.tjtrade.Service.IPayService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * <p>
 * 支付相关接口
 * </p>
 * <p>移植自老项目 {@code com.tianji.trade.controller.PayController}，路径加 {@code /v2} 前缀。</p>
 * <p><b>注意</b>：本接口依赖支付服务（tj-pay）。新项目 tj-pay 目前是空壳、
 * 没有 Pay 的 gRPC 契约，因此 {@code /v2/pay/channels} 会返回空列表、
 * {@code /v2/pay/order} 会返回"支付服务暂不可用"。接入后自动恢复。</p>
 */
@Tag(name = "支付相关接口", description = "支付申请与支付渠道查询")
@RestController
@RequestMapping("/v2/pay")
@RequiredArgsConstructor
public class PayController {

    private final IPayService payService;

    /** 支付申请，返回支付二维码 url */
    @Operation(summary = "支付申请,返回支付二维码url")
    @PostMapping("/order")
    public String applyPayOrder(@RequestBody PayApplyFormDTO payApply) {
        return payService.applyPayOrder(payApply);
    }

    /** 获取支付渠道列表 */
    @Operation(summary = "获取支付渠道列表接口")
    @GetMapping("/channels")
    public List<PayChannelVO> queryPayChannels() {
        return payService.queryPayChannels();
    }
}
