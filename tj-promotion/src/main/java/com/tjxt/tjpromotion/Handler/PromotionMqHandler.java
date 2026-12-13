package com.tjxt.tjpromotion.Handler;

import com.tjxt.tjpromotion.Model.Dto.UserCouponDTO;
import com.tjxt.tjpromotion.Service.IUserCouponService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Consumer;

/**
 * 促销消息消费者。
 * <p>函数名须与 definition、bindings 同步；各业务事件使用独立消费组和路由键。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class PromotionMqHandler {

    private final IUserCouponService userCouponService;

    /**
     * 监听领券/兑换消息并落库。
     * <p>对应老项目的 {@code PromotionMqHandler#listenCouponReceiveMessage}。</p>
     * @return 消费者
     */
    @Bean
    public Consumer<UserCouponDTO> listenCouponReceive() {
        return uc -> {
            // 1.健壮性处理：userId/couponId 是落库的必填项，缺了就直接丢弃并告警
            if (uc == null || uc.getUserId() == null || uc.getCouponId() == null) {
                log.error("接收到MQ消息有误，领券消息不完整：{}", uc);
                return;
            }
            // 2.落库。
            //    注意：这里还不是真正的幂等消费——issue_num < total_num 的条件 UPDATE 只防"超发"，
            //    user_coupon 表上没有 (user_id, coupon_id, status) 唯一键，outbox 的 at-least-once
            //    （relay 已发出但没来得及把 status 改成 1 时重发）可能给同一用户多插一张券。
            //    消息头里的 outboxEventId 已由 OutboxStreamPublisher 透传过来，消费端接
            //    tj-common 的 IdempotentConsumer.tryConsume(eventId)（processed_event 表已就绪）即可补上。
            //    老注释：幂等由 issue_num < total_num 的带条件 UPDATE 与兑换码状态回写共同保证
            log.debug("监听到领券消息，userId={}, couponId={}, serialNum={}",
                    uc.getUserId(), uc.getCouponId(), uc.getSerialNum());
            userCouponService.checkAndCreateUserCoupon(uc);
        };
    }
}
