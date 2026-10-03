package com.tjxt.messageservice.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.messageservice.Entity.NoticeTemplate;
import com.tjxt.messageservice.Model.Dto.NoticeTemplateDTO;
import com.tjxt.messageservice.Model.Dto.NoticeTemplateFormDTO;
import com.tjxt.messageservice.Model.Query.NoticeTemplatePageQuery;
import com.tjxt.tjcommon.Model.Dto.PageDTO;

/**
 * <p>
 * 通知模板 服务类
 * </p>
 */
public interface INoticeTemplateService extends IService<NoticeTemplate> {

    Long saveNoticeTemplate(NoticeTemplateFormDTO noticeTemplateFormDTO);

    void updateNoticeTemplate(NoticeTemplateFormDTO noticeTemplateFormDTO);

    PageDTO<NoticeTemplateDTO> queryNoticeTemplates(NoticeTemplatePageQuery pageQuery);

    NoticeTemplateDTO queryNoticeTemplate(Long id);

    NoticeTemplate queryByCode(String code);
}