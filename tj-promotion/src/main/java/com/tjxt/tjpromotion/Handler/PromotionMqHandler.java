package com.tjxt.tjpromotion.Handler;

import com.tjxt.tjpromotion.Model.Dto.UserCouponDTO;
import com.tjxt.tjpromotion.Service.IUserCouponService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Consumer;

/**
 * 领券消息消费者（纯 Spring Cloud Stream 函数式，替代老项目的
 * {@code handler/PromotionMqHandler} 上的 {@code @RabbitListener}）。
 *
 * <p><b>绑定名与函数名的关系</b>：输入绑定名遵循 SCSt 约定 {@code <函数名>-in-0} ——
 * 函数名 {@code listenCouponReceive} 对应绑定名 {@code listenCouponReceive-in-0}。
 * 这个名字刻意不叫 {@code couponReceive}：生产者绑定已经占了 {@code couponReceive-out-0}，
 * 两者同名（前缀）会被 SCSt 当成同一个函数的不同绑定，容易混淆。</p>
 *
 * <p><b>三处必须同步改</b>（少改一处消息就静默丢弃）：
 * {@code docker/nacos/promotion-service.yaml} 的
 * {@code spring.cloud.stream.function.definition}、
 * {@code spring.cloud.stream.bindings.listenCouponReceive-in-0}、
 * {@code spring.cloud.stream.rabbit.bindings.listenCouponReceive-in-0}，以及本方法名。</p>
 *
 * <p><b>链路</b>：{@code UserCouponServiceImpl.receiveCoupon/exchangeCoupon} 跑完 Lua
 * （时间/库存/限领的原子校验）后，把 {@link UserCouponDTO} 发到
 * {@code promotion.topic} / routingKey {@code coupon.receive}；本消费者收到后调用
 * {@code checkAndCreateUserCoupon} 真正落库（扣 issue_num + 写 user_coupon + 回写兑换码状态）。
 * 消峰的意义就在这里：Redis 先挡掉超发，数据库只处理"已经确定能发出去"的请求。</p>
 *
 * <p><b>为什么不 try/catch 吞掉异常</b>：落库失败（库存扣减失败、优惠券被删）必须让消息重试，
 * {@code shared-rabbitmq.yaml} 里默认消费者开了 {@code auto-bind-dlq/republish-to-dlq}，
 * 重试耗尽后会进死信队列，比"吞掉异常当成功"安全。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class PromotionMqHandler {

    private final IUserCouponService userCouponService;

    /**
     * 监听领券/兑换消息并落库。
     * <p>对应老项目的 {@code PromotionMqHandler#listenCouponReceiveMessage}。</p>
     */
    @Bean
    public Consumer<UserCouponDTO> listenCouponReceive() {
        return uc -> {
            // 1.健壮性处理：userId/couponId 是落库的必填项，缺了就直接丢弃并告警
            if (uc == null || uc.getUserId() == null || uc.getCouponId() == null) {
                log.error("接收到MQ消息有误，领券消息不完整：{}", uc);
                return;
            }
            // 2.落库（幂等由 issue_num < total_num 的带条件 UPDATE 与兑换码状态回写共同保证）
            log.debug("监听到领券消息，userId={}, couponId={}, serialNum={}",
                    uc.getUserId(), uc.getCouponId(), uc.getSerialNum());
            userCouponService.checkAndCreateUserCoupon(uc);
        };
    }
}
