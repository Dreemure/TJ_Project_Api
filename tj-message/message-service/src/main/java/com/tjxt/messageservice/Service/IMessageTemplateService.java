package com.tjxt.messageservice.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.messageservice.Entity.MessageTemplate;
import com.tjxt.messageservice.Model.Dto.MessageTemplateDTO;
import com.tjxt.messageservice.Model.Dto.MessageTemplateFormDTO;
import com.tjxt.messageservice.Model.Query.MessageTemplatePageQuery;
import com.tjxt.tjcommon.Model.Dto.PageDTO;

import java.util.List;

/**
 * <p>
 * 第三方短信平台签名和模板信息 服务类
 * </p>
 */
public interface IMessageTemplateService extends IService<MessageTemplate> {

    List<MessageTemplate> queryByNoticeTemplateId(Long id);

    Long saveMessageTemplate(MessageTemplateFormDTO messageTemplateDTO);

    void updateMessageTemplate(MessageTemplateFormDTO messageTemplateDTO);

    PageDTO<MessageTemplateDTO> queryMessageTemplates(MessageTemplatePageQuery pageQuery);

    MessageTemplateDTO queryMessageTemplate(Long id);
}
