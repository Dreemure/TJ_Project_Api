package com.tjxt.tjcommon.Utils;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 树形数据处理工具
 */
@Slf4j
public class TreeDataUtils {
    /**
     * 遍历树形数据并计算目标值（支持递归聚合）。
     *
     * @param data     树形数据列表
     * @param processor 计算处理器
     * @return 聚合结果；data 为空时返回 null
     * @param <T> 参与转换或查询的数据类型
     */
    public static <T> Object ergodicTreeCalculate(List<T> data, CalculateDataProcessor<T> processor) {
        if (CollUtils.isEmpty(data)) {
            return null;
        }
        Object result = null;
        for (var item : data) {
            var selfData = processor.getData(item);
            var childData = processor.getChildData(item);
            var childResult = ergodicTreeCalculate(childData, processor);
            var currentAllData = processor.calculate(selfData, childResult);
            processor.setResult(item, currentAllData);
            result = processor.calculate(result, currentAllData);
        }
        return result;
    }

    /**
     * 将树状数据转化成目标类型的列表数据，并建立数据之间的父子关系，采用了递归
     *
     * @param parentKey 父数据key
     * @param originData 原始树状数据
     * @param dataProcessor 数据转换器
     * @param clazz 目标类型
     * @param convert 原始数据转换成目标数据的转换器
     * @param targetData 目标数据放入到该列表中，该字段不能为空
     * @param <T> 目标数据类型
     * @param <R> 原始数据类型
     * @param filter 传入的过滤器
     */
    public static <T, R> void parseTreeToList(Object parentKey, List<R> originData,
                                              ToListDataProcessor<T, R> dataProcessor, Class<T> clazz,
                                              Convert<R, T> convert, List<T> targetData, Filter<R> filter) {
        if (CollUtils.isNotEmpty(originData)) {
            for (R data : originData) {
                T target = BeanUtils.copyBean(data, clazz, convert);
                dataProcessor.setParent(target, parentKey);
                targetData.add(target);
                parseTreeToList(dataProcessor.getKey(data), dataProcessor.getChildren(data), dataProcessor, clazz, convert, targetData, filter);
            }
        }
    }

    /**
     * 根据数据之间的父子关系将原始数据列表转化成树型数据，并将数据转化成目标类型
     * 适用场景 每一条数据都有一个唯一标识和父数据的唯一标识
     *
     * @param originData    原始数据，列表
     * @param clazz         目标类型class
     * @param dataProcessor 树形数据包装器
     * @param <T>           目标数据的类型
     * @param <R>           原始数据的类型
     * @return 目标数据类型的树状数据
     */
    public static <T, R> List<T> parseToTree(List<R> originData, Class<T> clazz, DataProcessor<T, R> dataProcessor) {
        return parseToTree(originData, clazz, null, dataProcessor, new DefaultFilter());
    }

    /**
     * 根据数据之间的父子关系将原始数据列表转化成树型数据，并将数据转化成目标类型
     * 适用场景 每一条数据都有一个唯一标识和父数据的唯一标识
     *
     * @param originData    原始数据，列表
     * @param clazz         目标类型class
     * @param dataProcessor 树形数据包装器
     * @param <T>           目标数据的类型
     * @param <R>           原始数据的类型
     * @return 目标数据类型的树状数据
     * @param filter 传入的过滤器
     */
    public static <T, R> List<T> parseToTree(List<R> originData, Class<T> clazz, DataProcessor<T, R> dataProcessor, Filter<R> filter) {
        return parseToTree(originData, clazz, null, dataProcessor, filter);
    }

    /**
     * 根据数据之间的父子关系将原始数据列表转化成树型数据，并将数据转化成目标类型
     * 适用场景 每一条数据都有一个唯一标识和父数据的唯一标识
     *
     * @param originData    原始数据，列表
     * @param clazz         目标类型class
     * @param dataProcessor 树形数据包装器
     * @param <T>           目标数据的类型
     * @param <R>           原始数据的类型
     * @return 目标数据类型的树状数据
     * @param convert 复制后补充映射字段的回调
     */
    public static <T, R> List<T> parseToTree(List<R> originData, Class<T> clazz, Convert<R,T> convert, DataProcessor<T, R> dataProcessor) {
        return parseToTree(originData, clazz, convert, dataProcessor, new DefaultFilter());
    }


    /**
     * 根据数据之间的父子关系将原始数据列表转化成树型数据，并将数据转化成目标类型
     *
     * @param originData    原始数据，列表
     * @param clazz         目标类型class
     * @param convert       从原始数据转换成目标数据的数据转化器
     * @param dataProcessor 树形数据包装器
     * @param <T>           目标数据的类型
     * @param <R>           原始数据的类型
     * @return 目标数据类型的树状数据
     * @param filter 传入的过滤器
     */
    public static <T, R> List<T> parseToTree(List<R> originData, Class<T> clazz, Convert<R, T> convert, DataProcessor<T, R> dataProcessor, Filter<R> filter) {
        //1.原始数据为空，返回一个空列表
        if (CollUtils.isEmpty(originData)) {
            return new ArrayList<>();
        }
        //2.初始化一个map用于搭建树形关系
        Map<Object, T> resultMap = new HashMap<>();
        //3.遍历数据
        originData.stream().forEach(r -> {
            if(!filter.filter(r)){
                return;
            }
            //3.1将数据转换为指定类型的数据
            T current = BeanUtils.copyBean(r, clazz, convert);
            //3.2给当前数据初始化一个空的子数据列表
            dataProcessor.setChild(current, new ArrayList<>());
            //3.3获取当前数据的唯一key
            Object key = dataProcessor.getKey(r);
            //3.4从resultMap中获取当前数据，主要把已经添加的数据的子数据copy出来
            T currentInMap = resultMap.get(key);
            if (currentInMap != null) {
                //3.5发现当前数据在resultMap中已经保存了，将它的子列表设置到新生成的目标数据中
                List<T> children = dataProcessor.getChild(currentInMap);
                dataProcessor.setChild(current, children);
            }

            //3.6获取当前数据的父数据key,如果父数据不存在初始化一个空
            Object parentKey = dataProcessor.getParentKey(r);
            T parent = resultMap.get(parentKey);
            //3.7初始化父数据
            if (parent == null) {
                parent = ReflectUtils.newInstance(clazz);
                dataProcessor.setChild(parent, new ArrayList<>());
            }
            //3.8将子数据添加到父数据的子列表中
            List<T> children = dataProcessor.getChild(parent);
            children.add(current);
            //3.9将父数据放入resultMap中
            resultMap.put(parentKey, parent);
            //3.10将子数据放入resultMap中
            resultMap.put(dataProcessor.getKey(r), current);
        });
        //4.将组装好的数据取出
        T t = resultMap.get(dataProcessor.getRootKey());
        return t== null ? null : dataProcessor.getChild(t);
    }

    /**
     * 树形数据处理器
     *
     * @param <T> 目标数据
     * @param <R> 原始数据
     */
    public interface DataProcessor<T, R> {
        /**
         * 从当前数据中获取父数据的key，也就是和父数据的关系
         *
         * @param r 待挂入树中的原始记录
         * @return 用来定位该记录父节点的关联值
         */
        Object getParentKey(R r);

        /**
         * 获取当前数据的标识
         *
         * @param r 待挂入树中的原始记录
         * @return 可被子记录引用的节点标识
         */
        Object getKey(R r);

        /**
         * 获取整个树的根数据
         *
         * @return 用于识别顶层记录的父节点标识
         */
        Object getRootKey();

        /**
         * 获取子数据列表
         *
         * @param t 要读取子节点的父节点
         * @return 父节点当前保存的子节点列表
         */
        List<T> getChild(T t);

        /**
         * 将子数据列表放入到父数据中
         *
         * @param parent 要写入子节点的父节点
         * @param child 属于该父节点的已组装子节点列表
         */
        void setChild(T parent, List<T> child);

    }

    /**
     * 定义展开树节点时如何提取节点标识、父子关系和子节点列表。
     */
    public interface ToListDataProcessor<T, R> {
        /**
         * 读取树节点的业务标识。
         *
         * @param r 当前要读取的树节点
         * @return 可写入子节点父级字段的标识
         */
        Object getKey(R r);

        /**
         * 在列表元素上记录其父节点标识。
         *
         * @param t 要补充父节点信息的列表元素
         * @param parentKey 父节点标识
         */
        void setParent(T t, Object parentKey);

        /**
         * 读取子节点。
         *
         * @param r 当前要读取的树节点
         * @return 符合条件的子节点列表
         */
        List<R> getChildren(R r);
    }

    /**
     * 定义树节点逐层计算所需的回调。
     */
    public interface CalculateDataProcessor<T> {

        /**
         * 读取当前节点参与计算的值。
         *
         * @param t 当前参与计算的树节点
         * @return 当前节点提供的基础值
         */
        Object getData(T t);

        /**
         * 读取子项数据。
         *
         * @param t 要查找下级节点的树节点
         * @return 符合条件的子项数据列表
         */
        List<T> getChildData(T t);

        /**
         * 根据本节点和子节点提供的值计算汇总结果。
         *
         * @param datas 本节点或子节点中参与计算的值
         * @return 传给父节点或写回当前节点的汇总值
         */
        Object calculate(Object ... datas);

        /**
         * 将汇总结果写回当前节点。
         *
         * @param t 接收计算结果的树节点
         * @param result 当前节点计算出的汇总值
         */
        void setResult(T t, Object result);
    }

    /**
     * 过滤器
     * @param <T> 待筛选的节点类型
     */
    public interface Filter<T>{
        /**
         * 筛选过滤器。
         *
         * @param t 集合中的唯一元素
         * @return 本次条件判断的结果
         */
        default boolean filter(T t){
            return true;
        }
    }

    /**
     * 承载默认过滤器处理过程中的数据与约定。
     */
    public static class DefaultFilter<T> implements Filter{

    }
}
