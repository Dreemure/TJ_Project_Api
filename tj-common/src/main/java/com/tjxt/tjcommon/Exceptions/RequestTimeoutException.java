package com.tjxt.tjcommon.Exceptions;

/**
 * 表示请求处理超时。
 */
public class RequestTimeoutException  extends CommonException{
    /**
     * 创建请求超时异常。
     *
     * @param message 供调用方识别失败或说明情况的消息
     */
    public RequestTimeoutException(String message) {
        super(message);
    }

    /**
     * 创建请求超时异常。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     */
    public RequestTimeoutException(int code, String message) {
        super(code, message);
    }

    /**
     * 创建请求超时异常并保留原始原因。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     * @param cause 导致此异常的原始异常
     */
    public RequestTimeoutException(int code, String message, Throwable cause) {
        super(code, message, cause);
    }
}
