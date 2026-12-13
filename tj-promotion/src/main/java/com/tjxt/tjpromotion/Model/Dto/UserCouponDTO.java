package com.tjxt.tjpromotion.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 领券/兑换券的 MQ 消息体。
 * <p>老项目 {@code UserCouponServiceImpl.receiveCoupon/exchangeCoupon} 校验通过后并不直接写库，
 * 而是把这张"待落库的券"以本对象发给 MQ（{@code promotion.topic} / routingKey {@code coupon.receive}），
 * 由消费端 {@code checkAndCreateUserCoupon} 落库。新项目沿用同样的消息体与时机，但投递改由事务性 outbox 完成：
 * 服务端写 outbox 事件 {@code coupon.receive}（本对象的 JSON），relay 按
 * {@code tj.outbox.routes.coupon.receive=couponReceive-out-0} 投到同一个交换机与 routingKey。</p>
 */
@Data
@Schema(description = "领券消息")
public class UserCouponDTO {

    @Schema(description = "用户id")
    private Long userId;

    @Schema(description = "优惠券id")
    private Long couponId;

    @Schema(description = "兑换码序列号（id），手动领取时为 null")
    private Integer serialNum;
}
