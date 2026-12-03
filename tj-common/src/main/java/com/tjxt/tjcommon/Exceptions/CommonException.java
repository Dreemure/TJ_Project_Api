package com.tjxt.tjcommon.Exceptions;

import lombok.Getter;

/**
 * 表示可携带响应状态和业务错误信息的失败。
 */
@Getter
public class CommonException extends RuntimeException{
    private final int code;

    /**
     * 创建带业务响应信息的异常。
     *
     * @param message 供调用方识别失败或说明情况的消息
     */
    public CommonException(String message) {
        super(message);
        this.code = 0;
    }

    /**
     * 创建带业务响应信息的异常并保留原始原因。
     *
     * @param message 供调用方识别失败或说明情况的消息
     * @param cause 导致此异常的原始异常
     */
    public CommonException(String message, Throwable cause) {
        super(message, cause);
        this.code = 0;
    }

    /**
     * 创建带业务响应信息的异常。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     */
    public CommonException(int code, String message) {
        super(message);
        this.code = code;
    }

    /**
     * 创建带业务响应信息的异常并保留原始原因。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     * @param cause 导致此异常的原始异常
     */
    public CommonException(int code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    /**
     * 读取异常对应的 HTTP 状态。
     *
     * @return 该计算或查询得到的数值
     */
    public int getStatus(){
        return 500;
    };
}
