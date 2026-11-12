package com.tjxt.payservice.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.paydomain.Model.Dto.PayChannelDTO;
import com.tjxt.payservice.Entity.PayChannel;

/**
 * <p>
 * 支付渠道 服务类
 * </p>
 *
 * <p>迁移自老项目 {@code com.tianji.pay.service.IPayChannelService}，方法集 1:1。</p>
 */
public interface IPayChannelService extends IService<PayChannel> {

    /**
     * 新增支付渠道。
     *
     * @param channelDTO 渠道信息（id 会被忽略）
     * @return 新增后的渠道id
     */
    Long addPayChannel(PayChannelDTO channelDTO);

    /**
     * 修改支付渠道。
     *
     * @param channelDTO 渠道信息（必须带 id，否则会被 MyBatis-Plus 拒绝）
     */
    void updatePayChannel(PayChannelDTO channelDTO);
}
