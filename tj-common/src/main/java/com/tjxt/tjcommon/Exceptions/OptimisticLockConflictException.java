package com.tjxt.tjcommon.Exceptions;

/** 请求提交的版本已失效，调用方需要重新读取记录。 */
public class OptimisticLockConflictException extends CommonException {
    public OptimisticLockConflictException() {
        super(409, "数据已变更，请刷新后重新编辑");
    }

    @Override
    public int getStatus() {
        return 409;
    }
}
