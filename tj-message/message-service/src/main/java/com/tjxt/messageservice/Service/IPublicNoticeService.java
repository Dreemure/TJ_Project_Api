package com.tjxt.messageservice.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.messageservice.Entity.NoticeTemplate;
import com.tjxt.messageservice.Entity.PublicNotice;

/**
 * <p>
 * 公告消息模板 服务类
 * </p>
 */
public interface IPublicNoticeService extends IService<PublicNotice> {

    /**
     * 把通知模板落成一条公共公告（「通知所有人」链路：用户进消息中心时再拉取进自己的收件箱）。
     *
     * <p>{@code bizId}/{@code bizType} 是<b>可空的跳转目标</b>：由调用方（通知任务）透传 ——
     * 同一条模板会被多个任务复用（推不同的课程/问答），只有任务那一层知道该跳到哪，
     * 所以目标只能从任务上取，不能从模板上取。两个都为空时表示这条公告不可跳转
     * （与加这两个字段之前的行为完全一致）。</p>
     *
     * @param noticeTemplate 通知模板（标题/内容/类型）
     * @param bizId          跳转目标的业务id（如课程id），可为 null
     * @param bizType        跳转目标的业务类型（如 COURSE/QA/NOTE），可为 null
     */
    void saveNoticeOfTemplate(NoticeTemplate noticeTemplate, Long bizId, String bizType);
}

