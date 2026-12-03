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
     * <p>通知任务链路（{@code NoticeTaskServiceImpl#handleTask}）已经改用下面那个带跳转目标的重载
     * （目标取自 {@code notice_task.biz_id / biz_type}）；这个签名保留给"模板驱动、确实没有业务对象"
     * 的调用方，行为与改造前一致。</p>
     * @param noticeTemplate 用于访问通知的依赖
     * @param users 传入的用户
     */
    void saveNoticeToInbox(NoticeTemplate noticeTemplate, List<UserDTO> users);

    /**
     * 按通知模板给一批用户写通知，并写入<b>可空的跳转目标</b>（{@code bizId} + {@code bizType}）。
     *
     * <p>当前调用方是定时/延期推送的通知任务（{@code NoticeTaskServiceImpl#handleTask}），
     * 目标来自任务上的 {@code notice_task.biz_id / biz_type}；管理端建任务时填了就会透传到这里，
     * 没填就是 null（不可跳转），与改造前一致。</p>
     *
     * <p>两个参数必须同时有值才构成有效目标，只传一个时前端无法决定跳向哪一页。</p>
     *
     * @param noticeTemplate 通知模板（标题/内容/类型）
     * @param users          收件人
     * @param bizId          跳转目标的业务id，可为 null
     * @param bizType        跳转目标的业务类型（QA / NOTE / COURSE 等），可为 null
     */
    void saveNoticeToInbox(NoticeTemplate noticeTemplate, List<UserDTO> users, Long bizId, String bizType);

    /**
     * 按指定内容向单个用户写入站内通知，不经过模板群发流程。
     * <p>通知类型和跳转参数遵守 SDK 契约，无效收件人跳过。
     *
     * @param userId  收件人（必填且 &gt; 0，否则直接返回）
     * @param type    通知类型，取值同 {@code NoticeType}（0系统/1笔记/2问答/3其它/4私信）；为 null 时按系统通知(0)处理
     * @param title   通知标题
     * @param content 通知内容
     * @param bizId   跳转目标的业务id，<b>null 表示没有跳转目标</b>
     * @param bizType 跳转目标的业务类型，<b>null 表示没有跳转目标</b>；与 bizId 成对使用
     * @param bizExt 传入的业务ext
     */
    void createInboxNotice(Long userId, Integer type, String title, String content,
                          Long bizId, String bizType, String bizExt);

    /**
     * 分页读取用户的站内消息。
     *
     * @param query 本次查询使用的筛选条件
     * @return 用户inbox的分页结果
     */
    PageDTO<UserInboxDTO> queryUserInBoxesPage(UserInboxQuery query);

    /**
     * 为目标用户写入站内消息。
     *
     * @param userInboxFormDTO 调用方传入的用户inbox表单数据
     * @return 该计算或查询得到的数值
     */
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
