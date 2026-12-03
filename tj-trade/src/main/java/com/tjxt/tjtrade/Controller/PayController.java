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
 * 交易侧的支付申请和渠道查询。请求通过 gRPC 调用支付服务。
 * 学习集群默认停用支付服务，联调前需启用服务并配置支付渠道。
 */
@Tag(name = "支付相关接口", description = "支付申请与支付渠道查询")
@RestController
@RequestMapping("/v2/pay")
@RequiredArgsConstructor
public class PayController {

    private final IPayService payService;

    /**
     * 支付申请，返回支付二维码 url
     *
     * @param payApply 调用方传入的支付apply表单数据
     * @return 生成或查询得到的apply支付订单文本
     */
    @Operation(summary = "支付申请,返回支付二维码url")
    @PostMapping("/order")
    public String applyPayOrder(@RequestBody PayApplyFormDTO payApply) {
        return payService.applyPayOrder(payApply);
    }

    /**
     * 获取支付渠道列表
     *
     * @return 支付渠道列表
     */
    @Operation(summary = "获取支付渠道列表接口")
    @GetMapping("/channels")
    public List<PayChannelVO> queryPayChannels() {
        return payService.queryPayChannels();
    }
}
