package com.tjxt.tjcommon.Exceptions;

/**
 * 429：请求被限流或临时锁定。
 */
public class TooManyRequestsException extends CommonException {

    /**
     * @param message 给调用方/用户看的提示
     */
    public TooManyRequestsException(String message) {
        super(429, message);
    }

    @Override
    public int getStatus() {
        return 429;
    }
}
