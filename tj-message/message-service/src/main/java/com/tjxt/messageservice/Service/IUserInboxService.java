package com.tjxt.messageservice.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.messageservice.Entity.NoticeTemplate;
import com.tjxt.messageservice.Entity.UserInbox;
import com.tjxt.messageservice.Model.Dto.UserInboxDTO;
import com.tjxt.messageservice.Model.Dto.UserInboxFormDTO;
import com.tjxt.messageservice.Model.Query.UserInboxQuery;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;

import java.util.List;

/**
 * <p>
 * 用户通知记录 服务类
 * </p>
 *
 * <p>「我的消息」相关的方法（列表 / 标记已读 / 未读数）一律只操作
 * {@code UserContext} 里的当前登录用户，不接收 userId 参数 —— 接收了就等于允许读写别人的收件箱。</p>
 */
public interface IUserInboxService extends IService<UserInbox> {

    /**
     * 按通知模板给一批用户写通知（不写跳转目标，等价于 {@code saveNoticeToInbox(notice, users, null, null)}）。
     *
     * <p>保留这个签名是为了不动现有调用方（{@code NoticeTaskServiceImpl#handleTask}）：
     * 通知模板表里没有业务对象，它确实给不出目标。需要跳转目标时用下面那个重载。</p>
     */
    void saveNoticeToInbox(NoticeTemplate noticeTemplate, List<UserDTO> users);

    /**
     * 按通知模板给一批用户写通知，并写入<b>可空的跳转目标</b>（{@code bizId} + {@code bizType}）。
     *
     * <p>给"由业务事件触发的通知"用（例如"某人赞了你的笔记"），由事件发起方把 noteId / NOTE 传进来。
     * 两个参数必须同时有值才构成有效目标，只传一个时前端无法决定跳向哪一页；
     * 当前没有调用方会传（模板驱动），所以线上这两列仍为 null。</p>
     *
     * @param noticeTemplate 通知模板（标题/内容/类型）
     * @param users          收件人
     * @param bizId          跳转目标的业务id，可为 null
     * @param bizType        跳转目标的业务类型（QA / NOTE / COURSE 等），可为 null
     */
    void saveNoticeToInbox(NoticeTemplate noticeTemplate, List<UserDTO> users, Long bizId, String bizType);

    PageDTO<UserInboxDTO> queryUserInBoxesPage(UserInboxQuery query);

    Long sentMessageToUser(UserInboxFormDTO userInboxFormDTO);

    /**
     * 把指定消息标记为已读（仅限当前登录用户自己的消息）。
     *
     * @param id 收件箱消息id
     */
    void markRead(Long id);

    /**
     * 把当前登录用户的全部未读消息标记为已读。
     */
    void markAllRead();

    /**
     * 统计当前登录用户的未读消息数（不含已过期消息）。
     *
     * @return 未读条数
     */
    Integer countUnread();
}
