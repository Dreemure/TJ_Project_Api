package com.tjxt.tjcommon.Exceptions;

/**
 * 数据库异常
 **/
public class DbException extends CommonException{
    /**
     * 创建数据库操作失败异常。
     *
     * @param message 供调用方识别失败或说明情况的消息
     */
    public DbException(String message) {
        super(message);
    }

    /**
     * 创建数据库操作失败异常。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     */
    public DbException(int code, String message) {
        super(code, message);
    }

    /**
     * 创建数据库操作失败异常并保留原始原因。
     *
     * @param code 业务编码
     * @param message 供调用方识别失败或说明情况的消息
     * @param cause 导致此异常的原始异常
     */
    public DbException(int code, String message, Throwable cause) {
        super(code, message, cause);
    }
}
