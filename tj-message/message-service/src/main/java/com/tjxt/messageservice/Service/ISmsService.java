package com.tjxt.messageservice.Service;


import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.messageservice.Entity.NoticeTemplate;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;

import java.util.List;

/**
 * 定义短信业务的服务契约。
 */
public interface ISmsService {

    /**
     * 根据模板编码与模板变量发送短信。
     *
     * @param noticeTemplate 用于访问通知的依赖
     * @param users 传入的用户
     */
    void sendMessageByTemplate(NoticeTemplate noticeTemplate, List<UserDTO> users);

    /**
     * 发送消息。
     *
     * @param smsInfoDTO 调用方传入的短信信息数据
     */
    void sendMessage(SmsInfoDTO smsInfoDTO);

    /**
     * 将短信发送交给异步处理流程。
     *
     * @param smsInfoDTO 调用方传入的短信信息数据
     */
    void sendMessageAsync(SmsInfoDTO smsInfoDTO);
}
