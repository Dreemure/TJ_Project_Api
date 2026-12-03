package com.tjxt.tjcommon.Exceptions;

/**
 * 表示请求参数或业务状态不满足处理要求。
 */
public class BadRequestException extends CommonException {
    private final int status = 400;

    /**
     * 创建请求错误异常。
     *
     * @param message 供调用方识别失败或说明情况的消息
     */
    public BadRequestException(String message) {
        super(400, message);
    }

    /**
     * 创建请求错误异常。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     */
    public BadRequestException(int code, String message) {
        super(code, message);
    }

    /**
     * 创建请求错误异常并保留原始原因。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     * @param cause 导致此异常的原始异常
     */
    public BadRequestException(int code, String message, Throwable cause) {
        super(code, message, cause);
    }
}
