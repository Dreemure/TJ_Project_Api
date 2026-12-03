package com.tjxt.tjlearning.Mq;

import com.tjxt.tjlearning.Entity.InteractionReply;
import com.tjxt.tjlearning.Service.IInteractionReplyService;
import com.tjxt.tjmicroservice.Model.Dto.Remark.LikedTimesDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 点赞数变更消费者（纯 Spring Cloud Stream 函数式，不再使用 Spring AMQP 的 {@code @RabbitListener}）。
 *
 * <p>输入绑定名 {@code listenReplyLikedTimesChange-in-0}，
 * destination / group / binding-routing-key 见 {@code docker/nacos/learning-service.yaml}。</p>
 *
 * <p><b>★ 它写的列已经不是接口的出参来源（本次变更）</b>：{@code interaction_reply.liked_times}
 * 仍由本消费端异步回写，但 {@code ReplyVO#likedTimes} 已改为实时调用 remark 的
 * {@code GetLikedTimes}。保留这条链路是为了不打断既有数据流（且 DB 列本身就是历史数据的一部分），
 * 只是它不再影响前端看到的数字。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class LikeTimesChangeListener {

    private final IInteractionReplyService replyService;

    /**
     * 回答/评论的点赞数变更，批量更新到 {@code InteractionReply.likedTimes}。
     *
     * <p>入参声明成数组而不是 {@code List<LikedTimesDTO>}：JSON 载荷两者完全一样（都是数组），
     * 但数组类型不需要泛型信息就能反序列化，不依赖框架是否传 conversionHint，更稳。</p>
     * @return 消费者
     */
    @Bean
    public Consumer<LikedTimesDTO[]> listenReplyLikedTimesChange() {
        return likedTimesDTOs -> {
            log.debug("监听到回答或评论的点赞数变更");
            if (likedTimesDTOs == null || likedTimesDTOs.length == 0) {
                return;
            }
            List<InteractionReply> list = new ArrayList<>(likedTimesDTOs.length);
            for (LikedTimesDTO dto : likedTimesDTOs) {
                InteractionReply r = new InteractionReply();
                r.setId(dto.getBizId());
                r.setLikedTimes(dto.getLikedTimes());
                list.add(r);
            }
            replyService.updateBatchById(list);
        };
    }
}
