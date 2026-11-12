package com.tjxt.messageservice.Service;


import com.tjxt.messagedomain.Model.Dto.SmsInfoDTO;
import com.tjxt.messageservice.Entity.NoticeTemplate;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;

import java.util.List;

public interface ISmsService {

    void sendMessageByTemplate(NoticeTemplate noticeTemplate, List<UserDTO> users);

    void sendMessage(SmsInfoDTO smsInfoDTO);

    void sendMessageAsync(SmsInfoDTO smsInfoDTO);
}
