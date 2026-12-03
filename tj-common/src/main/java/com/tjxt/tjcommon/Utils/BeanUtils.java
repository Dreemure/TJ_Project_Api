package com.tjxt.tjcommon.Utils;

import cn.hutool.core.bean.BeanUtil;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 继承自 hutool 的BeanUtil，增加了bean转换时自定义转换器的功能
 */
public class BeanUtils extends BeanUtil {

    private BeanUtils(){}

    /**
     * 将原对象转换成目标对象，对于字段不匹配的字段可以使用转换器处理
     *
     * @param source  原对象
     * @param clazz   目标对象的class
     * @param convert 转换器
     * @param <R>     原对象类型
     * @param <T>     目标对象类型
     * @return 目标对象
     */
    public static <R, T> T copyBean(R source, Class<T> clazz, Convert<R, T> convert) {
        T target = copyBean(source, clazz);
        if (convert != null) {
            convert.convert(source, target);
        }
        return target;
    }
    /**
     * 将原对象转换成目标对象，对于字段不匹配的字段可以使用转换器处理
     *
     * @param source  原对象
     * @param clazz   目标对象的class
     * @param <R>     原对象类型
     * @param <T>     目标对象类型
     * @return 目标对象
     */
    public static <R, T> T copyBean(R source, Class<T> clazz){
        if (source == null) {
            return null;
        }
        return toBean(source, clazz);
    }

    /**
     * 逐项复制源列表中的属性并生成目标类型的列表。
     *
     * @param list 待转换的记录列表
     * @param clazz 目标Java类型
     * @param <R> 参与转换或查询的数据类型
     * @param <T> 参与转换或查询的数据类型
     * @return 符合条件的对象复制工具列表列表
     */
    public static <R, T> List<T> copyList(List<R> list, Class<T> clazz) {
        if (list == null || list.isEmpty()) {
            return CollUtils.emptyList();
        }
        return copyToList(list, clazz);
    }

    /**
     * 逐项复制源列表中的属性并生成目标类型的列表。
     *
     * @param list 待转换的记录列表
     * @param clazz 目标Java类型
     * @param convert 复制后补充映射字段的回调
     * @param <R> 参与转换或查询的数据类型
     * @param <T> 参与转换或查询的数据类型
     * @return 符合条件的对象复制工具列表列表
     */
    public static <R, T> List<T> copyList(List<R> list, Class<T> clazz, Convert<R, T> convert) {
        if (list == null || list.isEmpty()) {
            return CollUtils.emptyList();
        }
        return list.stream().map(r -> copyBean(r, clazz, convert)).collect(Collectors.toList());
    }
}
