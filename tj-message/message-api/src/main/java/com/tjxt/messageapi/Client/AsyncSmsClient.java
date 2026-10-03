package com.tjxt.messageapi.Client;

import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;

public class AsyncSmsClient {

    private static final String BINDING_NAME = "asyncSms-out-0";

    private final StreamMqHelper mqHelper;

    public AsyncSmsClient(StreamMqHelper mqHelper) {
        this.mqHelper = mqHelper;
    }

    public void sendMessage(SmsInfoDTO smsInfoDTO) {
        mqHelper.sendAsync(BINDING_NAME, smsInfoDTO);
    }
}