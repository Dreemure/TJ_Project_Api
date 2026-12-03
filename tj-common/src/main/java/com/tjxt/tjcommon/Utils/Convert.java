package com.tjxt.tjcommon.Utils;

/**
 * 对原对象进行计算，设置到目标对象中
 **/
public interface Convert<R,T>{
    /**
     * 将源对象的补充字段映射到目标对象。
     *
     * @param origin 传入的原始
     * @param target 要写入或转换到的目标
     */
    public void convert(R origin, T target);
}
