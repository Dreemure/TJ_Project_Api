package com.tjxt.tjtrade.Service;

import com.tjxt.tjtrade.Model.Dto.OrderDelayQueryDTO;
import com.tjxt.tjtrade.Model.Dto.PayApplyFormDTO;
import com.tjxt.tjtrade.Model.Vo.PayChannelVO;

import java.util.List;

/**
 * 支付相关服务。
 * <p>移植自老项目 {@code com.tianji.trade.service.IPayService}。
 * 底层走 pay-api 的 {@code com.tjxt.payapi.Client.PayGrpcClient}（同步 gRPC，通道 {@code pay-service}），
 * 该客户端自身已降级（失败返回 null/空集合）：</p>
 * <ul>
 *     <li>{@link #queryPayChannels()} 在支付服务不可用时返回空列表；</li>
 *     <li>{@link #applyPayOrder} 拿不到支付链接时抛"支付服务暂不可用，请稍后重试"（下单不能假装成功）；</li>
 *     <li>{@link #queryPayResult} 查不到结果时不判定未支付、不取消订单，详见实现类注释。</li>
 * </ul>
 */
public interface IPayService {

    /**
     * 查询可用（status=1）的支付渠道列表
     *
     * @return 支付渠道列表
     */
    List<PayChannelVO> queryPayChannels();

    /**
     * 发起支付：返回支付二维码/跳转 url
     *
     * @param payApply 调用方传入的支付apply表单数据
     * @return 生成或查询得到的apply支付订单文本
     */
    String applyPayOrder(PayApplyFormDTO payApply);

    /**
     * 延迟消息回调：查询支付结果，未支付则重新投递延迟消息，档位耗尽则取消订单
     *
     * @param message 供调用方识别失败或说明情况的消息
     */
    void queryPayResult(OrderDelayQueryDTO message);
}
