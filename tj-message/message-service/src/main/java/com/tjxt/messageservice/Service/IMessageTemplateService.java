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

    /**
     * 按通知模板ID查询消息模板。
     *
     * @param id 消息模板 ID
     * @return 消息模板列表
     */
    List<MessageTemplate> queryByNoticeTemplateId(Long id);

    /**
     * 保存消息模板。
     *
     * @param messageTemplateDTO 调用方传入的消息模板表单数据
     * @return 查询得到或新生成的标识
     */
    Long saveMessageTemplate(MessageTemplateFormDTO messageTemplateDTO);

    /**
     * 更新消息模板。
     *
     * @param messageTemplateDTO 调用方传入的消息模板表单数据
     */
    void updateMessageTemplate(MessageTemplateFormDTO messageTemplateDTO);

    /**
     * 查询消息模板。
     *
     * @param pageQuery 分页和筛选条件
     * @return 消息模板的分页结果
     */
    PageDTO<MessageTemplateDTO> queryMessageTemplates(MessageTemplatePageQuery pageQuery);

    /**
     * 查询消息模板。
     *
     * @param id 消息模板 ID
     * @return 消息模板
     */
    MessageTemplateDTO queryMessageTemplate(Long id);
}
