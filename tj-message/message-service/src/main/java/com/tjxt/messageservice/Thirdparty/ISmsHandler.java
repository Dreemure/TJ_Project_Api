package com.tjxt.messageservice.Thirdparty;

import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.messageservice.Entity.MessageTemplate;

/**
 * 第三方接口对接平台
 */
public interface ISmsHandler {

    /**
     * 发送短信
     */
    void send(SmsInfoDTO platformSmsInfoDTO, MessageTemplate template);

}

