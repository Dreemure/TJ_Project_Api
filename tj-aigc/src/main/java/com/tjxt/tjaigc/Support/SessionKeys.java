package com.tjxt.tjaigc.Support;

import com.tjxt.tjcommon.Exceptions.BadRequestException;

/**
 * 生成带用户标识的会话键，避免不同用户共用记录。
 */
public final class SessionKeys {
    private SessionKeys() {}

    public static String session(long userId, String sessionId) {
        if (sessionId == null || !sessionId.matches("[a-f0-9-]{36}")) {
            throw new BadRequestException("会话不存在");
        }
        return "aigc:session:" + userId + ":" + sessionId;
    }
}
