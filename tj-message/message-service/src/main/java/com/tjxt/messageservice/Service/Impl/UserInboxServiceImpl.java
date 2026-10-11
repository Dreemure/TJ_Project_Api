package com.tjxt.messageservice.Service.Impl;

import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.messageservice.Config.MessageProperties;
import com.tjxt.messageservice.Constants.MessageErrorInfo;
import com.tjxt.messageservice.Entity.NoticeTemplate;
import com.tjxt.messageservice.Entity.PublicNotice;
import com.tjxt.messageservice.Entity.UserInbox;
import com.tjxt.messageservice.Enums.NoticeType;
import com.tjxt.messageservice.Mapper.UserInboxMapper;
import com.tjxt.messageservice.Model.Dto.UserInboxDTO;
import com.tjxt.messageservice.Model.Dto.UserInboxFormDTO;
import com.tjxt.messageservice.Model.Query.UserInboxQuery;
import com.tjxt.messageservice.Service.IPublicNoticeService;
import com.tjxt.messageservice.Service.IUserInboxService;
import com.tjxt.tjcommon.Exceptions.ForbiddenException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.AssertUtils;
import com.tjxt.tjcommon.Utils.BooleanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * <p>
 * 用户通知记录 服务实现类
 * </p>
 *
 * <p><b>身份来源</b>：所有「我的消息」操作的用户id都从 {@link UserContext} 取（网关透传后由过滤器写入），
 * 不从请求参数取 —— 参数化的 userId 等于把越权入口开放给前端。</p>
 */
@Service
@RequiredArgsConstructor
public class UserInboxServiceImpl extends ServiceImpl<UserInboxMapper, UserInbox> implements IUserInboxService {

    /**
     * publisher=0 表示消息来自系统（公告、模板推送），没有真实发送者
     */
    private static final Long SYSTEM_PUBLISHER = 0L;

    /**
     * 系统消息的发送者展示名：表里只有 publisher=0 这个标记，没有昵称可查，给个固定文案即可
     */
    private static final String SYSTEM_SENDER_NAME = "系统";

    /**
     * 单次拉取公告的上限，避免用户首次进入消息中心时一次拉爆（沿用原实现的上限）
     */
    private static final int NOTICE_PULL_LIMIT = 200;

    private final MessageProperties properties;
    private final IPublicNoticeService publicNoticeService;
    private final UserGrpcClient userClient;

    @Override
    public void saveNoticeToInbox(NoticeTemplate notice, List<UserDTO> users) {
        // 保留原签名并委托给带跳转目标的重载，行为与改造前完全一致（不写 biz_id / biz_type）。
        // 之所以保留：现有唯一调用方 NoticeTaskServiceImpl#handleTask 手上只有模板与用户，
        // 模板表里没有任何业务对象（见那个重载的注释），无法凭空给出目标。
        saveNoticeToInbox(notice, users, null, null);
    }

    @Override
    public void saveNoticeToInbox(NoticeTemplate notice, List<UserDTO> users, Long bizId, String bizType) {
        LocalDateTime pushTime = LocalDateTime.now();
        LocalDateTime expireTime = pushTime.plusMonths(properties.getMessageTtlMonths());
        // 1.初始化信箱数据
        List<UserInbox> list = new ArrayList<>(users.size());
        // 2.组装
        for (UserDTO user : users) {
            UserInbox box = new UserInbox();
            box.setTitle(notice.getTitle());
            box.setContent(notice.getContent());
            box.setUserId(user.getId());
            box.setType(notice.getType());
            box.setPushTime(pushTime);
            box.setExpireTime(expireTime);
            // 跳转目标：由调用方显式给出（可空）。通知模板/公告是"模板驱动"的，里面没有业务对象，
            // 所以当前调用方不传 —— 将来接"某人赞了你的笔记"这类业务事件时，由事件发起方直接传，
            // 本方法不做任何猜测、不编造 id。
            box.setBizId(bizId);
            box.setBizType(bizType);
            list.add(box);
        }
        // 3.保存
        saveBatch(list);
    }

    @Override
    @Transactional
    public PageDTO<UserInboxDTO> queryUserInBoxesPage(UserInboxQuery query) {
        // 1.获取用户信息
        Long userId = UserContext.getUser();
        // 2.查询用户信箱中的最后一条公告，确认本次加载公告的最早时间点
        //    说明：原实现调用的是 UserInboxMapper#queryLatestPublicNotice，但全仓库没有对应的
        //    XML/注解 SQL（方法一被调用就抛 Invalid bound statement），因此改为等价的 Wrapper 查询：
        //    publisher=0 即"非私信"（私信的 publisher 是发送者id），按推送时间取最新一条。
        UserInbox latest = lambdaQuery()
                .eq(UserInbox::getUserId, userId)
                .eq(UserInbox::getPublisher, SYSTEM_PUBLISHER)
                .orderByDesc(UserInbox::getPushTime)
                .last("LIMIT 1")
                .one();
        // 2.1.默认时间点是当前时间减去公告的最大有效期时间（未过期的最早公告时间）
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime minTime = now.minusMonths(properties.getNoticeTtlMonths());
        // 2.2.如果有最后一条公告，判断公告时间是不是比最早时间要晚
        if (latest != null && latest.getPushTime().isAfter(minTime)) {
            // 用户上次加载时间比最早时间晚，更新一下时间
            minTime = latest.getPushTime();
        }
        // 3.按照发布时间倒序，查看公告箱中的消息，最多加载200条
        Page<PublicNotice> page = new Page<PublicNotice>(1, NOTICE_PULL_LIMIT)
                .addOrder(OrderItem.desc("push_time"));
        page = publicNoticeService.lambdaQuery()
                .ge(PublicNotice::getPushTime, minTime)
                .page(page);
        // 4.将公告写入用户收件箱
        if (CollUtils.isNotEmpty(page.getRecords())) {
            saveNoticeListToInbox(page.getRecords(), userId);
        }
        // 5.分页查询收件箱信息：只查当前用户；type/read 为"不传即不过滤"；已过期的不返回
        Page<UserInbox> userInboxPage = query.toMpPage("push_time", false);
        userInboxPage = lambdaQuery()
                .eq(UserInbox::getUserId, userId)
                .eq(query.getType() != null, UserInbox::getType, query.getType())
                // 前端契约的参数名是 read，落到表字段是 is_read
                .eq(query.getRead() != null, UserInbox::getIsRead, query.getRead())
                // expire_time 已经过去的不再展示给用户端（严格大于当前时间才算未过期）
                .gt(UserInbox::getExpireTime, now)
                .page(userInboxPage);
        // 6.实体字段名（is_read/push_time）与前端契约（read/createTime）不一致，必须显式转换
        return PageDTO.of(userInboxPage, toDtoList(userInboxPage.getRecords()));
    }

    /**
     * 实体列表 → 前端契约 DTO 列表。
     *
     * <p>为什么不用 {@code PageDTO.of(page, UserInboxDTO.class)}：那条路走 Hutool 的按名拷贝，
     * {@code isRead}/{@code pushTime} 与 DTO 的 {@code read}/{@code createTime} 名字对不上，拷不过去；
     * 而且私信还需要补发送者昵称/头像（本地表只有 publisher id，用户信息在 tj-user）。</p>
     *
     * @param records 当前页的收件箱实体
     * @return DTO 列表（入参为空时返回空列表）
     */
    private List<UserInboxDTO> toDtoList(List<UserInbox> records) {
        if (CollUtils.isEmpty(records)) {
            return CollUtils.emptyList();
        }
        // 1.收集需要补昵称/头像的发送者id：publisher=0（系统）不需要查
        Set<Long> publisherIds = records.stream()
                .map(UserInbox::getPublisher)
                .filter(id -> id != null && !id.equals(SYSTEM_PUBLISHER))
                .collect(Collectors.toSet());
        // 2.一次批量查用户信息；UserGrpcClient 内部已对 gRPC 异常降级（返回空集合），此处不必再兜异常
        Map<Long, UserDTO> userMap = CollUtils.isEmpty(publisherIds)
                ? CollUtils.emptyMap()
                : userClient.queryUserByIds(publisherIds).stream()
                        .collect(Collectors.toMap(UserDTO::getId, Function.identity(), (a, b) -> a));
        // 3.逐条转换
        List<UserInboxDTO> list = new ArrayList<>(records.size());
        for (UserInbox record : records) {
            UserInboxDTO dto = new UserInboxDTO();
            dto.setId(record.getId());
            dto.setType(record.getType());
            dto.setTitle(record.getTitle());
            dto.setContent(record.getContent());
            // 跳转目标（biz_id / biz_type）：直接透传，两张表加列时就允许为空，
            // 不做任何兜底、也不参与筛选（UserInboxQuery 刻意不加这两个条件：
            // 「按业务目标筛消息」目前没有业务场景，加了只会多一个用不到的索引与一条分支）。
            // ⚠️ 现状如实说明：私信链路（sentMessageToUser）会写入发送方传来的值；
            // 通知/公告两条链路虽然提供了带 bizId/bizType 的重载，但**当前没有任何调用方传值**
            // （模板表/公告表里本来就没有业务对象），所以那两条链路写出来的仍然是 null。
            // 前端必须按"有值才跳转"处理。
            dto.setBizId(record.getBizId());
            dto.setBizType(record.getBizType());
            // 表字段 is_read → 契约字段 read；null 按"未读"处理，避免前端拿到 null 判断出错
            dto.setRead(BooleanUtils.isTrue(record.getIsRead()));
            // 表字段 push_time → 契约字段 createTime
            dto.setCreateTime(record.getPushTime());
            // 发送者：系统消息给固定文案；私信取用户昵称/头像，取不到就留空，由前端兜底展示
            Long publisher = record.getPublisher();
            if (publisher == null || publisher.equals(SYSTEM_PUBLISHER)) {
                dto.setSenderName(SYSTEM_SENDER_NAME);
            } else {
                UserDTO sender = userMap.get(publisher);
                if (sender != null) {
                    dto.setSenderName(sender.getName());
                    dto.setSenderIcon(sender.getIcon());
                }
                // sender == null：用户服务不可用或用户已注销，senderName/senderIcon 保持为空
            }
            list.add(dto);
        }
        return list;
    }

    private void saveNoticeListToInbox(List<PublicNotice> notices, Long userId) {
        // 保留原签名（公告拉取链路），委托给带跳转目标的重载：公共公告表里没有业务对象。
        saveNoticeListToInbox(notices, userId, null, null);
    }

    /**
     * 把公告列表写入某个用户的收件箱（{@code pull mode}：用户进消息中心时才批量落库）。
     *
     * <p>{@code bizId}/{@code bizType} 是<b>可空的跳转目标</b>：公告是"面向所有人"的模板内容，
     * 表 {@code public_notice} 里只有标题/内容/时间，没有指向任何业务对象的字段，
     * 所以当前调用方（{@code queryUserInBoxesPage}）只能传 null。
     * 提供这两个参数是为了将来"带业务目标的公告"能直接写入，而不是让每条公告都变成不可跳转。</p>
     */
    private void saveNoticeListToInbox(List<PublicNotice> notices, Long userId, Long bizId, String bizType) {
        List<UserInbox> list = new ArrayList<>(notices.size());
        for (PublicNotice notice : notices) {
            UserInbox box = new UserInbox();
            box.setTitle(notice.getTitle());
            box.setContent(notice.getContent());
            box.setUserId(userId);
            box.setType(notice.getType());
            box.setPushTime(notice.getPushTime());
            box.setExpireTime(notice.getExpireTime());
            box.setBizId(bizId);
            box.setBizType(bizType);
            list.add(box);
        }
        saveBatch(list);
    }

    @Override
    public Long sentMessageToUser(UserInboxFormDTO userInboxFormDTO) {
        // 1.计算时间
        LocalDateTime pushTime = LocalDateTime.now();
        LocalDateTime expireTime = pushTime.plusMonths(properties.getMessageTtlMonths());
        // 2.获取当前用户
        Long userId = UserContext.getUser();
        // 3.组织数据
        UserInbox inbox = new UserInbox();
        inbox.setUserId(userInboxFormDTO.getUserId());
        inbox.setContent(userInboxFormDTO.getContent());
        inbox.setType(NoticeType.PRIVATE_MESSAGE.getValue());
        inbox.setPushTime(pushTime);
        inbox.setExpireTime(expireTime);
        inbox.setPublisher(userId);
        // 跳转目标：由发送方按需给出（可空）。私信是本模块唯一"发送方可直接指定目标"的入口，
        // 所以这里如实透传表单里的值，不做兜底、不猜类型；两个字段都没传时前端按"不可跳转"处理。
        inbox.setBizId(userInboxFormDTO.getBizId());
        inbox.setBizType(userInboxFormDTO.getBizType());
        save(inbox);
        return inbox.getId();
    }

    @Override
    public void markRead(Long id) {
        // 1.当前登录用户：只认上下文，不认参数
        Long userId = UserContext.getUser();
        // 2.先查出来判断归属，而不是直接 update
        //    —— 只按 id 更新等于允许任何人把别人的消息标记为已读（越权写）
        UserInbox inbox = getById(id);
        AssertUtils.isNotNull(inbox, MessageErrorInfo.INBOX_MESSAGE_NOT_EXISTS);
        if (!Objects.equals(inbox.getUserId(), userId)) {
            throw new ForbiddenException(MessageErrorInfo.INBOX_MESSAGE_NOT_BELONG_TO_YOU);
        }
        // 3.已经是已读就直接返回：接口做成幂等，前端重复点击不会报错，也省掉一次无意义的行更新
        if (BooleanUtils.isTrue(inbox.getIsRead())) {
            return;
        }
        // 4.更新时依然带上 user_id 条件做双保险（并发下消息不会易主，但条件写全没有坏处）
        lambdaUpdate()
                .set(UserInbox::getIsRead, true)
                .eq(UserInbox::getId, id)
                .eq(UserInbox::getUserId, userId)
                .update();
    }

    @Override
    public void markAllRead() {
        // 只把当前用户的未读刷成已读：加上 is_read=false 条件，已读的行不参与更新（减少无谓的行锁与 binlog）
        Long userId = UserContext.getUser();
        lambdaUpdate()
                .set(UserInbox::getIsRead, true)
                .eq(UserInbox::getUserId, userId)
                .eq(UserInbox::getIsRead, false)
                .update();
    }

    @Override
    public Integer countUnread() {
        // 未读 + 未过期：过滤条件必须与列表接口一致，否则角标数和列表条数对不上
        Long userId = UserContext.getUser();
        long count = lambdaQuery()
                .eq(UserInbox::getUserId, userId)
                .eq(UserInbox::getIsRead, false)
                .gt(UserInbox::getExpireTime, LocalDateTime.now())
                .count();
        return Math.toIntExact(count);
    }
}
