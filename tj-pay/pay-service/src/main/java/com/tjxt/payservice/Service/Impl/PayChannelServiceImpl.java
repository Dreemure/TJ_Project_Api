package com.tjxt.payservice.Service.Impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.paydomain.Model.Dto.PayChannelDTO;
import com.tjxt.payservice.Entity.PayChannel;
import com.tjxt.payservice.Mapper.PayChannelMapper;
import com.tjxt.payservice.Service.IPayChannelService;
import com.tjxt.tjcommon.Utils.BeanUtils;
import org.springframework.stereotype.Service;

/**
 * <p>
 * 支付渠道 服务实现类
 * </p>
 *
 * <p>迁移自老项目 {@code com.tianji.pay.service.impl.PayChannelServiceImpl}，逻辑 1:1：
 * 属性拷贝（hutool {@code BeanUtil}）→ 落库。渠道没有状态机与幂等要求，
 * 渠道码的合法性由 {@code PayChannelDTO} 上的 {@code @Pattern} 与调用方的 {@code @Valid} 保证。</p>
 */
@Service
public class PayChannelServiceImpl extends ServiceImpl<PayChannelMapper, PayChannel> implements IPayChannelService {

    @Override
    public Long addPayChannel(PayChannelDTO channelDTO) {
        // 1.属性转换（id 为 null，由数据库自增生成）
        PayChannel payChannel = BeanUtils.toBean(channelDTO, PayChannel.class);
        // 2.保存
        save(payChannel);
        return payChannel.getId();
    }

    @Override
    public void updatePayChannel(PayChannelDTO channelDTO) {
        // 1.属性转换
        PayChannel payChannel = BeanUtils.toBean(channelDTO, PayChannel.class);
        // 2.保存（Controller 已把 path 上的 id 写进 DTO，MyBatis-Plus 按主键更新）
        updateById(payChannel);
    }
}
