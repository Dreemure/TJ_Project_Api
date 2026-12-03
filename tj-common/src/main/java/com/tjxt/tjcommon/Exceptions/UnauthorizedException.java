package com.tjxt.tjcommon.Exceptions;

import lombok.Getter;

/**
 * 表示调用方缺少有效认证。
 */
@Getter
public class UnauthorizedException extends CommonException{
    private final int status = 401;

    /**
     * 创建未获认证异常。
     *
     * @param message 供调用方识别失败或说明情况的消息
     */
    public UnauthorizedException(String message) {
        super(401, message);
    }

    /**
     * 创建未获认证异常。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     */
    public UnauthorizedException(int code, String message) {
        super(code, message);
    }

    /**
     * 创建未获认证异常并保留原始原因。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     * @param cause 导致此异常的原始异常
     */
    public UnauthorizedException(int code, String message, Throwable cause) {
        super(code, message, cause);
    }
}
