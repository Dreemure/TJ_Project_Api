package com.tjxt.tjtrade.Model.Dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 订单状态延迟查询的 MQ 通知消息。
 * <p>移植自老项目 {@code com.tianji.trade.domain.dto.OrderDelayQueryDTO}。</p>
 *
 * <p>作为 {@code trade.delay.topic} 上 {@code delay.order.query} 的消息体：
 * 每消费一次就 {@link #removeFirst()} 取下一个延迟档位，用剩余档位重新投递，
 * 直到支付成功或档位耗尽（超时取消订单）。</p>
 */
@Data
public class OrderDelayQueryDTO {

    /** 订单id */
    private Long orderId;

    /**
     * 延迟通知的间隔，默认是 3 秒、5 秒、15 秒、30 秒、60 秒、2 分钟共 6 次延迟查询，
     * 最后再加一档 30 分钟检查；中间支付成功后可以随时取消任务。
     */
    private List<Long> delayMillis;

    /**
     * 构造初始延迟查询消息。
     *
     * @param orderId 订单id
     * @return 含 7 个延迟档位的消息体
     */
    public static OrderDelayQueryDTO init(Long orderId) {
        OrderDelayQueryDTO dto = new OrderDelayQueryDTO();
        dto.setOrderId(orderId);
        List<Long> list = new ArrayList<>(7);
        list.add(3000L);
        list.add(5000L);
        list.add(15000L);
        list.add(30000L);
        list.add(60000L);
        list.add(120000L);
        list.add(1567000L); // 30分钟检查，如果依然未支付则取消订单
        dto.setDelayMillis(list);
        return dto;
    }

    /**
     * 取出并移除第一个延迟档位（即本次消息实际延迟的毫秒数）。
     *
     * @return 本档延迟毫秒数
     */
    public long removeFirst() {
        return delayMillis.remove(0);
    }
}
