package com.tjxt.messageservice.Processor;

import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.messageservice.Service.ISmsService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Consumer;

/**
 * 异步短信消费者（纯 Spring Cloud Stream 函数式，不再使用 Spring AMQP 的 {@code @RabbitListener}）。
 *
 * <p>输入绑定名 {@code listenSmsMessage-in-0}，destination {@code sms.direct}、
 * binding-routing-key {@code sms.message}，见 {@code docker/nacos/message-service.yaml}。</p>
 *
 * <p>说明：本类位于 {@code Processor} 包下（与 PowerJob 的 Processor 同名易混），
 * 但它是 MQ 消费端而非定时任务处理器。</p>
 */
@Configuration
@RequiredArgsConstructor
public class SmsMessageProcessor {

    private final ISmsService smsService;

    /**
     * 收到短信发送请求就投递给短信服务。
     * @return 消费者
     */
    @Bean
    public Consumer<SmsInfoDTO> listenSmsMessage() {
        return smsInfoDTO -> smsService.sendMessage(smsInfoDTO);
    }
}
