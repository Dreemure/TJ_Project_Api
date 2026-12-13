package com.tjxt.tjpromotion.Handler;

import com.tjxt.tjcommon.Autoconfigure.Outbox.IdempotentConsumer;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxStreamPublisher;
import com.tjxt.tjpromotion.Model.Dto.UserCouponDTO;
import com.tjxt.tjpromotion.Service.IUserCouponService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 促销消息消费者。
 * <p>函数名须与 definition、bindings 同步；各业务事件使用独立消费组和路由键。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class PromotionMqHandler {

    /** processed_event 的业务命名空间：同一 outboxEventId 在这个 service + eventType 下只消费一次 */
    private static final String IDEMPOTENT_SERVICE = "promotion";
    private static final String IDEMPOTENT_EVENT_TYPE = "coupon.receive";

    private final IUserCouponService userCouponService;
    private final IdempotentConsumer idempotentConsumer;
    private final TransactionTemplate transactionTemplate;

    /**
     * 监听领券/兑换消息并落库。
     * <p>对应老项目的 {@code PromotionMqHandler#listenCouponReceiveMessage}。</p>
     * <p>幂等：消息头带 {@code outboxEventId} 时先登记 {@code promotion/coupon.receive/<id>}，
     * 重复投递直接 ACK；没有该头（手动回放/老消息）只 WARN 一次，继续交给
     * {@code user_coupon} 的 {@code (user_id, coupon_id)} 唯一键兜底。</p>
     * <p>登记 processed_event 与落库必须在同一事务里：否则落库失败回滚后事件行已提交，
     * 消息重投时会被误判为"已消费"而丢事件。{@link TransactionTemplate} 包住两者，
     * {@link IdempotentConsumer#tryConsume} 会加入这个外层事务。</p>
     * @return 消费者
     */
    @Bean
    public Consumer<Message<UserCouponDTO>> listenCouponReceive() {
        // 原：
        // public Consumer<UserCouponDTO> listenCouponReceive() {
        //     return uc -> {
        //         if (uc == null || uc.getUserId() == null || uc.getCouponId() == null) {
        //             log.error("接收到MQ消息有误，领券消息不完整：{}", uc);
        //             return;
        //         }
        //         userCouponService.checkAndCreateUserCoupon(uc);
        //     };
        // }
        // 老注释：幂等由 issue_num < total_num 的带条件 UPDATE 与兑换码状态回写共同保证
        //         ——那只防超发，防不住 outbox at-least-once 的重复投递。
        AtomicBoolean missingHeaderWarned = new AtomicBoolean(false);
        return message -> {
            // 1.健壮性处理：userId/couponId 是落库的必填项，缺了就直接丢弃并告警
            UserCouponDTO uc = message == null ? null : message.getPayload();
            if (uc == null || uc.getUserId() == null || uc.getCouponId() == null) {
                log.error("接收到MQ消息有误，领券消息不完整：{}", uc);
                return;
            }
            log.debug("监听到领券消息，userId={}, couponId={}, serialNum={}",
                    uc.getUserId(), uc.getCouponId(), uc.getSerialNum());

            // 2.消费端幂等：优先按 outboxEventId 去重；手工重放没有这个头时只能靠 DB 唯一键
            String outboxEventId = outboxEventIdOf(message);
            if (outboxEventId == null) {
                warnMissingOutboxEventIdOnce(missingHeaderWarned, IDEMPOTENT_EVENT_TYPE);
                userCouponService.checkAndCreateUserCoupon(uc);
                return;
            }
            Boolean firstConsume = transactionTemplate.execute(status -> {
                if (!idempotentConsumer.tryConsume(IDEMPOTENT_SERVICE, IDEMPOTENT_EVENT_TYPE, outboxEventId)) {
                    return false;
                }
                // 3.落库。user_coupon 的唯一键是最后一道防线：即使 processed_event 被清理/漏登记，
                //    重复 INSERT 也只会命中 DuplicateKeyException，由 service 按"已发放"处理。
                userCouponService.checkAndCreateUserCoupon(uc);
                return true;
            });
            if (Boolean.FALSE.equals(firstConsume)) {
                // 重复消息正常返回 = ACK，不抛异常，避免无意义的重试/死信
                log.info("领券消息重复投递，已消费过，直接 ACK：outboxEventId={}, userId={}, couponId={}",
                        outboxEventId, uc.getUserId(), uc.getCouponId());
            }
        };
    }

    /**
     * 读取 outbox 事件 id，兼容 header 值为 Long/Integer/String 的情况。
     *
     * @return 去重 id；header 缺失或为空时返回 null
     */
    private static String outboxEventIdOf(Message<?> message) {
        if (message == null) {
            return null;
        }
        Object value = message.getHeaders().get(OutboxStreamPublisher.EVENT_ID_HEADER);
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    /**
     * 缺少 outboxEventId 时只告警一次，避免手动回放/老消息刷日志。
     */
    private static void warnMissingOutboxEventIdOnce(AtomicBoolean warned, String eventType) {
        if (warned.compareAndSet(false, true)) {
            log.warn("{} 消息缺少 {} 头（手动回放或老消息），本次跳过 processed_event 去重，仅靠 user_coupon 唯一键兜底",
                    eventType, OutboxStreamPublisher.EVENT_ID_HEADER);
        }
    }
}
