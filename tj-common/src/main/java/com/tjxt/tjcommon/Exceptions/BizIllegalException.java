package com.tjxt.tjcommon.Exceptions;

/**
 * 业务不合法异常
 **/
public class BizIllegalException extends CommonException{
    /**
     * 创建业务规则校验失败异常。
     *
     * @param message 供调用方识别失败或说明情况的消息
     */
    public BizIllegalException(String message) {
        super(message);
    }

    /**
     * 创建业务规则校验失败异常。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     */
    public BizIllegalException(int code, String message) {
        super(code, message);
    }

    /**
     * 创建业务规则校验失败异常并保留原始原因。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     * @param cause 导致此异常的原始异常
     */
    public BizIllegalException(int code, String message, Throwable cause) {
        super(code, message, cause);
    }
}
