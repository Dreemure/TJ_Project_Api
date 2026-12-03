package com.tjxt.tjcommon.Model.Dto;

import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.Convert;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 分页结果。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "分页结果")
public class PageDTO<T> {

    @Schema(description = "总条数")
    protected Long total;

    @Schema(description = "总页码数")
    protected Long pages;

    @Schema(description = "当前页数据")
    protected List<T> list;

    /**
     * 处理空。
     *
     * @param total 传入的总量
     * @param pages 数据库分页对象，提供记录及总条数
     * @param <T> 参与转换或查询的数据类型
     * @return 空的分页结果
     */
    public static <T> PageDTO<T> empty(Long total, Long pages) {
        return new PageDTO<>(total, pages, CollUtils.emptyList());
    }

    /**
     * 处理空。
     *
     * @param page 分页参数或已查出的分页对象
     * @param <T> 参与转换或查询的数据类型
     * @return 空的分页结果
     */
    public static <T> PageDTO<T> empty(Page<?> page) {
        return new PageDTO<>(page.getTotal(), page.getPages(), CollUtils.emptyList());
    }

    /**
     * 将数据库分页及其记录转换为接口分页结果。
     *
     * @param page 分页参数或已查出的分页对象
     * @param <T> 参与转换或查询的数据类型
     * @return 分页的分页结果
     */
    public static <T> PageDTO<T> of(Page<T> page) {
        if (page == null) {
            return new PageDTO<>();
        }
        if (CollUtils.isEmpty(page.getRecords())) {
            return empty(page);
        }
        return new PageDTO<>(page.getTotal(), page.getPages(), page.getRecords());
    }

    /**
     * 将数据库分页及其记录转换为接口分页结果。
     *
     * @param page 分页参数或已查出的分页对象
     * @param mapper 把源记录映射为目标记录的回调
     * @param <T> 参与转换或查询的数据类型
     * @param <R> 参与转换或查询的数据类型
     * @return 分页的分页结果
     */
    public static <T, R> PageDTO<T> of(Page<R> page, Function<R, T> mapper) {
        if (page == null) {
            return new PageDTO<>();
        }
        if (CollUtils.isEmpty(page.getRecords())) {
            return empty(page);
        }
        return new PageDTO<>(page.getTotal(), page.getPages(),
                page.getRecords().stream().map(mapper).collect(Collectors.toList()));
    }

    /**
     * 将数据库分页及其记录转换为接口分页结果。
     *
     * @param page 分页参数或已查出的分页对象
     * @param list 待转换的记录列表
     * @param <T> 参与转换或查询的数据类型
     * @return 分页的分页结果
     */
    public static <T> PageDTO<T> of(Page<?> page, List<T> list) {
        return new PageDTO<>(page.getTotal(), page.getPages(), list);
    }

    /**
     * 将数据库分页及其记录转换为接口分页结果。
     *
     * @param page 分页参数或已查出的分页对象
     * @param clazz 目标Java类型
     * @param <T> 参与转换或查询的数据类型
     * @param <R> 参与转换或查询的数据类型
     * @return 分页的分页结果
     */
    public static <T, R> PageDTO<T> of(Page<R> page, Class<T> clazz) {
        return new PageDTO<>(page.getTotal(), page.getPages(), BeanUtils.copyList(page.getRecords(), clazz));
    }

    /**
     * 将数据库分页及其记录转换为接口分页结果。
     *
     * @param page 分页参数或已查出的分页对象
     * @param clazz 目标Java类型
     * @param convert 复制后补充映射字段的回调
     * @param <T> 参与转换或查询的数据类型
     * @param <R> 参与转换或查询的数据类型
     * @return 分页的分页结果
     */
    public static <T, R> PageDTO<T> of(Page<R> page, Class<T> clazz, Convert<R, T> convert) {
        return new PageDTO<>(page.getTotal(), page.getPages(), BeanUtils.copyList(page.getRecords(), clazz, convert));
    }

    /**
     * 判断当前分页是否没有记录。
     *
     * @return 分页中没有记录时为 {@code true}
     */
    @Schema(hidden = true)
    @JSONField(serialize = false, deserialize = false)
    public boolean isEmpty() {
        return list == null || list.isEmpty();
    }
}
