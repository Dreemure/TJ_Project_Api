package com.tjxt.tjmicroservice.Cache;

import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.CategoryBasicDTO;
import com.github.benmanes.caffeine.cache.Cache;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 分类缓存管理。
 * 职责：基于 Caffeine 缓存一级分类数据（key=分类id），提供分类名称拼接、分类查询等业务方法。
 * 数据来源：通过 CourseGrpcClient 调用课程服务获取全部分类，懒加载进缓存。
 * 使用：注入本类后调用 getCategoryMap() 等方法，首次访问自动加载缓存。
 * 分类数据变更后各进程最迟在本地 TTL 到期时刷新；基础 TTL 设为 5 分钟，
 * 避免跨实例旧数据驻留过久。
 */
@RequiredArgsConstructor // 为类中所有 final 字段和 @NonNull 字段自动生成一个构造函数
@Slf4j
public class CategoryCache {
    private final Cache<String, Map<Long, CategoryBasicDTO>> categoryCaches;

    private final CourseGrpcClient courseGrpcClient;

    public Map<Long, CategoryBasicDTO> getCategoryMap() {
        Map<Long, CategoryBasicDTO> cached = categoryCaches.getIfPresent("CATEGORY");
        if (cached != null) {
            return cached;
        }
        List<CategoryBasicDTO> list = courseGrpcClient.getAllOfOneLevel();
        if (list == null || list.isEmpty()) {
            // 远程失败或课程服务尚未就绪时不能把空集合缓存 30 分钟，
            // 否则一次瞬时故障会让分类名称长时间为空。
            log.warn("课程分类远程查询返回空结果，本次不写入本地缓存");
            return CollUtils.emptyMap();
        }
        Map<Long, CategoryBasicDTO> loaded = list.stream()
                .collect(Collectors.toMap(CategoryBasicDTO::getId, Function.identity()));
        categoryCaches.put("CATEGORY", loaded);
        return loaded;
    }

    public String getCategoryNames(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return "";
        // 1.读取分类缓存
        Map<Long, CategoryBasicDTO> map = getCategoryMap();
        // 2.根据id查询分类名称并组装
        StringBuilder sb = new StringBuilder();
        for (Long id : ids) {
            sb.append(map.get(id).getName()).append("/");
        }
        // 3.返回结果
        return sb.deleteCharAt(sb.length() - 1).toString();
    }

    public List<String> getCategoryNameList(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return CollUtils.emptyList();
        }
        // 1.读取分类缓存
        Map<Long, CategoryBasicDTO> map = getCategoryMap();
        // 2.根据id查询分类名称并组装
        List<String> list = new ArrayList<>(ids.size());
        for (Long id : ids) {
            list.add(map.get(id).getName());
        }
        // 3.返回结果
        return list;
    }

    public List<CategoryBasicDTO> queryCategoryByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return CollUtils.emptyList();
        }
        Map<Long, CategoryBasicDTO> map = getCategoryMap();
        return ids.stream()
                .map(map::get)
                .collect(Collectors.toList());
    }

    public List<String> getNameByLv3Ids(List<Long> lv3Ids) {
        Map<Long, CategoryBasicDTO> map = getCategoryMap();
        List<String> list = new ArrayList<>(lv3Ids.size());
        for (Long lv3Id : lv3Ids) {
            CategoryBasicDTO lv3 = map.get(lv3Id);
            CategoryBasicDTO lv2 = map.get(lv3.getParentId());
            CategoryBasicDTO lv1 = map.get(lv2.getParentId());
            list.add(lv1.getName() + "/" + lv2.getName() + "/" + lv3.getName());
        }
        return list;
    }

    public String getNameByLv3Id(Long lv3Id) {
        Map<Long, CategoryBasicDTO> map = getCategoryMap();
        CategoryBasicDTO lv3 = map.get(lv3Id);
        CategoryBasicDTO lv2 = map.get(lv3.getParentId());
        CategoryBasicDTO lv1 = map.get(lv2.getParentId());
        return lv1.getName() + "/" + lv2.getName() + "/" + lv3.getName();
    }
}
