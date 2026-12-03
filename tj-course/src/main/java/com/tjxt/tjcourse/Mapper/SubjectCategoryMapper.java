package com.tjxt.tjcourse.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjcourse.Entity.SubjectCategory;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * <p>
 * 课程分类关系表 Mapper 接口
 * </p>
 */
public interface SubjectCategoryMapper extends BaseMapper<SubjectCategory> {

    /**
     * 批量写入题目分类关联。
     *
     * @param subjectCategoryList 传入的题目分类列表
     * @return 该计算或查询得到的数值
     */
    @Insert("<script>INSERT INTO subject_category (subject_id,first_cate_id,second_cate_id,third_cate_id) " +
            "value <foreach collection='scs' item='sc'  separator=','>(#{sc.subjectId},#{sc.firstCateId}," +
            "#{sc.secondCateId},#{sc.thirdCateId})</foreach></script>")
    int batchInsert(@Param("scs") List<SubjectCategory> subjectCategoryList);

    /**
     * 获取指定课程分类下所有课程的数量
     *
     * @param categoryId 用于统计关联题目的课程分类 ID
     * @param level 分类层级，用于选择对应的一级、二级或三级分类列
     * @return 符合分类条件的题目关联记录数
     */
    @Select("<script>select count(*) from subject_category where 1= 1 <if test='level==1'> and first_cate_id=#{categoryId} </if> " +
            "<if test='level==2'> and second_cate_id=#{categoryId} </if>" +
            "<if test='level==3'> and third_cate_id=#{categoryId} </if>" +
            "</script>")
    int countSubjectNum(@Param("categoryId") Long categoryId, @Param("level") Integer level);

}

