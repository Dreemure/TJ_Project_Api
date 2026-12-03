package com.tjxt.tjcourse.Mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjcourse.Entity.Category;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * <p>
 * 课程分类 Mapper 接口
 * </p>
 */
public interface CategoryMapper extends BaseMapper<Category> {

    String COLUMNS = "c.id,c.name,c.parent_id,c.level,c.priority,c.status,c.create_time,c.update_time,c.creater,c.updater,c.deleted";

    /**
     * 分类树需要读取完整目录，此固定查询显式保留逻辑删除过滤。
     *
     * @return 分类列表
     */
    @InterceptorIgnore(illegalSql = "true")
    @Select("SELECT " + COLUMNS + " FROM category c WHERE c.deleted = 0")
    List<Category> listUndeleted();

    /**
     * 按子项ID读取分类。
     *
     * @param childId 子项 ID
     * @return 分类
     */
    @Select("select " + COLUMNS + " from category c LEFT JOIN category c2 on c.id=c2.parent_id where c2.id=#{childId} limit 1") // #{参数名} 插入参数
    Category getByChildId(@Param("childId") Long childId); // 定义参数
}

