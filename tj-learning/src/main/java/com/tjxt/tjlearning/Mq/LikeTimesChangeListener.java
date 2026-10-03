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
