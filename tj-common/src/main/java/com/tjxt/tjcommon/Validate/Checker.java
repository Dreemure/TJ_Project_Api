package com.tjxt.tjcommon.Validate;

/**
 * 实现后在接口访问时如果接口实现了这个接口
 * 会被自动自行接口check进行校验
 **/
public interface Checker<T> {
    /**
     * 用于实现validation不能校验的数据逻辑
     */
    default void check(){

    }

    /**
     * 检查校验器。
     *
     * @param data 要封装的业务数据
     */
    default void check(T data){

    }
}
