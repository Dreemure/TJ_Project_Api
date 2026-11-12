package com.tjxt.messageapi.Client;

import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Constants.MqConstants;

public class AsyncSmsClient {

    private final StreamMqHelper mqHelper;

    public AsyncSmsClient(StreamMqHelper mqHelper) {
        this.mqHelper = mqHelper;
    }

    /**
     * 异步发送短信。
     * <p>绑定名必须取 {@link MqConstants.Binding#SMS_OUT}：它在 message-service.yaml 里指向
     * 交换机 {@code sms.direct} + routingKey {@code sms.message}，正好对上消费端
     * SmsMessageProcessor 的队列绑定（sms.message.queue）。</p>
     * <p>注意：这里以前写死的是 {@code "asyncSms-out-0"}，该名字在任何 yaml 里都没有声明，
     * StreamBridge 会临时新建一个同名交换机并把消息发进去——没有任何队列绑定它，短信会静默丢失。</p>
     */
    public void sendMessage(SmsInfoDTO smsInfoDTO) {
        mqHelper.sendAsync(MqConstants.Binding.SMS_OUT, smsInfoDTO);
    }
}