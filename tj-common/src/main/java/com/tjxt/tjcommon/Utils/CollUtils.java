package com.tjxt.tjcommon.Utils;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.collection.IterUtil;
import com.tjxt.tjcommon.Validate.Checker;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 继承自 hutool 的集合工具类
 */
public class CollUtils extends CollectionUtil {

    private CollUtils(){}

    /**
     * 获取表示没有元素的列表。
     *
     * @param <T> 参与转换或查询的数据类型
     * @return 不可修改的空列表
     */
    public static <T> List<T> emptyList() {
        return Collections.emptyList();
    }

    /**
     * 获取表示没有元素的集合。
     *
     * @param <T> 参与转换或查询的数据类型
     * @return 不可修改的空集合
     */
    public static <T> Set<T> emptySet() {
        return Collections.emptySet();
    }

    /**
     * 获取没有键值记录的映射。
     *
     * @param <K> 键的类型
     * @param <V> 值的类型
     * @return 不可修改的空映射
     */
    public static <K,V> Map<K, V> emptyMap() {
        return Collections.emptyMap();
    }

    /**
     * 创建只包含指定元素的集合。
     *
     * @param t 集合中的唯一元素
     * @param <T> 参与转换或查询的数据类型
     * @return 包含指定元素的不可修改集合
     */
    public static <T> Set<T> singletonSet(T t) {
        return Collections.singleton(t);
    }

    /**
     * 创建只包含指定元素的列表。
     *
     * @param t 集合中的唯一元素
     * @param <T> 参与转换或查询的数据类型
     * @return 包含指定元素的不可修改列表
     */
    public static <T> List<T> singletonList(T t) {
        return Collections.singletonList(t);
    }

    /**
     * 把输入列表中的值转换为整数。
     *
     * @param originList 待转换的原始列表
     * @return 转换后的整数列表，输入为空时返回 {@code null}
     */
    public static List<Integer> convertToInteger(List<String> originList){
        return CollUtils.isNotEmpty(originList) ? originList.stream().map(NumberUtils::parseInt).collect(Collectors.toList()) : null;
    }

    /**
     * 把输入列表中的值转换为长整数。
     *
     * @param originLIst 待转换的原始列表
     * @return 转换后的长整数列表，输入为空时返回 {@code null}
     */
    public static List<Long> convertToLong(List<String> originLIst){
        return CollUtils.isNotEmpty(originLIst) ? originLIst.stream().map(NumberUtils::parseLong).collect(Collectors.toList()) : null;
    }

    /**
     * 以 conjunction 为分隔符将集合转换为字符串 如果集合元素为数组、Iterable或Iterator，则递归组合其为字符串
     * @param collection 集合
     * @param conjunction 分隔符
     * @param <T> 集合元素类型
     * @return 连接后的字符串
     * See Also: IterUtil.join(Iterator, CharSequence)
     */
    public static <T> String join(Collection<T> collection, CharSequence conjunction) {
        if (null == collection || collection.isEmpty()) {
            return null;
        }
        return IterUtil.join(collection.iterator(), conjunction);
    }

    /**
     * 跳过空元素并用逗号拼接其余元素。
     *
     * @param collection 要拼接的元素集合，忽略其中的空值
     * @param conjunction 兼容既有调用的参数，当前实现使用固定逗号
     * @param <T> 参与转换或查询的数据类型
     * @return 用逗号拼接的文本，没有非空元素时返回 {@code null}
     */
    public static <T> String joinIgnoreNull(Collection<T> collection, CharSequence conjunction) {
        if (null == collection || collection.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (T t : collection) {
            if(t == null) continue;
            sb.append(t).append(",");
        }
        if(sb.length() <= 0){
            return null;
        }
        return sb.deleteCharAt(sb.length() - 1).toString();
    }

    /**
     * 集合校验逻辑
     *
     * @param data 要校验的集合
     * @param checker 校验器
     * @param <T> 集合元素类型
     */
    public static  <T> void  check(List<T> data, Checker<T> checker){
        if(data == null){
            return;
        }
        for (T t : data){
            checker.check(t);
        }
    }

    /**
     * 集合校验逻辑
     *
     * @param data 要校验的集合
     * @param <T> 集合元素类型
     */
    public static  <T extends Checker<T>> void  check(List<T> data){
        if(data == null){
            return;
        }
        for (T t : data){
            t.check();
        }
    }

    /**
     * 将元素加入到集合中，为null的过滤掉
     *
     * @param list 集合
     * @param data 要添加的数据
     * @param <T> 元素类型
     */
    @SafeVarargs
    public static <T> void add(Collection<T> list, T... data) {
        if (list == null || ArrayUtils.isEmpty(data)) {
            return;
        }
        for (T t : data) {
            if (ObjectUtils.isNotEmpty(t)) {
                list.add(t);
            }
        }
    }
    //将两个集合出现次数相加
    /**
     * 对两个映射中相同 ID 的计数求和。
     *
     * @param map1 待合并的第一组元素计数
     * @param map2 待合并的第二组元素计数，在两组非空时同时承载结果
     * @return 合并后的映射；两个映射都非空时结果写入第二个映射
     */
    public static Map<Long, Integer> union(Map<Long, Integer> map1, Map<Long, Integer> map2) {
        if (CollUtils.isEmpty(map1)) {
            return map2;
        } else if (CollUtils.isEmpty(map2)) {
            return map1;
        }
        for (Map.Entry<Long, Integer> entry : map1.entrySet()) {
            map2.compute(entry.getKey(), (k, num) -> NumberUtils.null2Zero(num) + entry.getValue());
        }
        return map2;
    }

    /**
     * 从列表首元素提取指定字段。
     *
     * @param list 待转换的记录列表
     * @param function 从首元素提取返回值的函数
     * @param <T> 参与转换或查询的数据类型
     * @param <R> 参与转换或查询的数据类型
     * @return 从首元素提取的值，列表为空时返回 {@code null}
     */
    public static <T,R> R getFiledOfFirst(List<T> list, Function<T, R> function) {
        if (CollUtils.isEmpty(list)) {
            return null;
        }
        return function.apply(list.getFirst());
    }
}
