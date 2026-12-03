package com.tjxt.tjcommon.Exceptions;

import lombok.Getter;

/**
 * 表示调用方无权执行请求操作。
 */
@Getter
public class ForbiddenException extends CommonException{
    private final int status = 403;

    /**
     * 创建操作被禁止异常。
     *
     * @param message 供调用方识别失败或说明情况的消息
     */
    public ForbiddenException(String message) {
        super(403, message);
    }

    /**
     * 创建操作被禁止异常。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     */
    public ForbiddenException(int code, String message) {
        super(code, message);
    }

    /**
     * 创建操作被禁止异常并保留原始原因。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     * @param cause 导致此异常的原始异常
     */
    public ForbiddenException(int code, String message, Throwable cause) {
        super(code, message, cause);
    }
}
