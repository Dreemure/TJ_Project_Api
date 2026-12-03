package com.tjxt.messageservice.Thirdparty;

import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.messageservice.Entity.MessageTemplate;

/**
 * 第三方接口对接平台
 */
public interface ISmsHandler {

    /**
     * 发送短信
     * @param platformSmsInfoDTO 调用方传入的短信信息数据
     * @param template 用于访问消息的依赖
     */
    void send(SmsInfoDTO platformSmsInfoDTO, MessageTemplate template);

}

