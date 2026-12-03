package com.tjxt.tjaigc.Service;

import com.tjxt.tjaigc.Entity.ChatSession;

import java.util.List;

/**
 * 按用户维护会话与历史记录。
 */
public interface IChatSessionService {
    /**
     * 创建助手会话。
     *
     * @param userId 用户 ID
     * @return 新建的助手会话
     */
    ChatSession create(long userId);

    /**
     * 按用户与会话标识读取会话详情。
     *
     * @param userId 用户 ID
     * @param sessionId 会话标识
     * @return 指定用户的会话对象
     * @throws com.tjxt.tjcommon.Exceptions.BadRequestException 会话不存在或已删除时
     */
    ChatSession get(long userId, String sessionId);

    /**
     * 保存助手会话，校验读取时的更新时间并推进传入对象的更新时间。
     *
     * @param userId 用户 ID
     * @param session 当前会话及待保存内容，更新时间应保留为读取时的值
     * @throws com.tjxt.tjcommon.Exceptions.BadRequestException 会话已被并发修改或删除时
     */
    void save(long userId, ChatSession session);

    /**
     * 读取指定用户的历史会话摘要，读取时可补导入尚未转存的 Redis 旧会话。
     *
     * @param userId 用户 ID
     * @return 按更新时间倒序排列的未删除会话摘要，最多 100 条
     */
    List<ChatSession> history(long userId);

    /**
     * 删除指定用户的会话并清空内容，在存储中保留删除标记。
     *
     * @param userId 用户 ID
     * @param sessionId 会话标识
     * @throws com.tjxt.tjcommon.Exceptions.BadRequestException 会话正在使用、已不存在或删除时遇到并发修改
     */
    void delete(long userId, String sessionId);

    /**
     * 设置指定用户会话的标题。
     *
     * @param userId 用户 ID
     * @param sessionId 会话标识
     * @param title 长度为 1 至 80 的非空标题，保存前会去掉首尾空白
     * @throws com.tjxt.tjcommon.Exceptions.BadRequestException 标题无效、会话不可用或保存冲突时
     */
    void rename(long userId, String sessionId, String title);

    /**
     * 提交对助手回答的反馈。
     *
     * @param userId 用户 ID
     * @param sessionId 会话标识
     * @param messageId 会话中助手回复的消息 ID
     * @param vote 反馈类型，可为 {@code up}、{@code down}、{@code report} 或 {@code clear}
     * @throws com.tjxt.tjcommon.Exceptions.BadRequestException 反馈类型无效、回复不存在或保存冲突时
     */
    void feedback(long userId, String sessionId, String messageId, String vote);
}
