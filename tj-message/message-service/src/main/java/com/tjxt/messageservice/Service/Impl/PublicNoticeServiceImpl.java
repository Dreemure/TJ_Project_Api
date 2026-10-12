package com.tjxt.messageservice.Service.Impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.messageservice.Config.MessageProperties;
import com.tjxt.messageservice.Entity.NoticeTemplate;
import com.tjxt.messageservice.Entity.PublicNotice;
import com.tjxt.messageservice.Mapper.PublicNoticeMapper;
import com.tjxt.messageservice.Service.IPublicNoticeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * <p>
 * 公告消息模板 服务实现类
 * </p>
 */
@Service
@RequiredArgsConstructor
public class PublicNoticeServiceImpl extends ServiceImpl<PublicNoticeMapper, PublicNotice> implements IPublicNoticeService {

    private final MessageProperties messageProperties;
    @Override
    public void saveNoticeOfTemplate(NoticeTemplate noticeTemplate, Long bizId, String bizType) {
        LocalDateTime now = LocalDateTime.now();
        PublicNotice notice = new PublicNotice();
        notice.setTitle(noticeTemplate.getTitle());
        notice.setContent(noticeTemplate.getContent());
        notice.setPushTime(now);
        notice.setType(noticeTemplate.getType());
        notice.setExpireTime(now.plusMonths(messageProperties.getNoticeTtlMonths()));
        // 跳转目标：由调用方（通知任务）透传，任务上填了就有值、没填就是 null（= 不可跳转，行为与改造前一致）。
        // ★ 不透传的后果不是"少一个字段"，而是"通知所有人"这条链路的公告永远点不进去：
        //   用户在消息中心拉取公告时，收件箱行是从本表复制的，本表没有值，收件箱里自然也是空。
        notice.setBizId(bizId);
        notice.setBizType(bizType);
        save(notice);
    }
}

