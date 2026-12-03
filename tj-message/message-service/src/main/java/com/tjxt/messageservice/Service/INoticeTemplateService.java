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

    /**
     * 保存通知模板。
     *
     * @param noticeTemplateFormDTO 调用方传入的通知模板表单数据
     * @return 查询得到或新生成的标识
     */
    Long saveNoticeTemplate(NoticeTemplateFormDTO noticeTemplateFormDTO);

    /**
     * 更新通知模板。
     *
     * @param noticeTemplateFormDTO 调用方传入的通知模板表单数据
     */
    void updateNoticeTemplate(NoticeTemplateFormDTO noticeTemplateFormDTO);

    /**
     * 查询通知模板。
     *
     * @param pageQuery 分页和筛选条件
     * @return 通知模板的分页结果
     */
    PageDTO<NoticeTemplateDTO> queryNoticeTemplates(NoticeTemplatePageQuery pageQuery);

    /**
     * 查询通知模板。
     *
     * @param id 通知模板 ID
     * @return 通知模板
     */
    NoticeTemplateDTO queryNoticeTemplate(Long id);

    /**
     * 按编码查询通知模板。
     *
     * @param code 业务编码
     * @return 通知模板
     */
    NoticeTemplate queryByCode(String code);
}