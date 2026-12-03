package com.tjxt.tjxeam.Mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjmicroservice.Model.Dto.IdAndNumDTO;
import com.tjxt.tjxeam.Entity.Question;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * <p>
 * 题目 Mapper 接口
 * </p>
 */
public interface QuestionMapper extends BaseMapper<Question> {

    /**
     * 统计指定创建人维护的题库题目数量。
     *
     * @param createrIds 创建人 ID 集合
     * @return ID与num列表
     */
    List<IdAndNumDTO> countQuestionOfCreater(@Param("createrIds") List<Long> createrIds);

    /**
     * 按用量分页读取问题。
     *
     * @param page 分页参数或已查出的分页对象
     * @param filters 限定候选题目的筛选条件
     * @return 问题的分页结果
     */
    @Select("""
            SELECT q.*, COALESCE(ref.num, 0) AS use_times
            FROM question q
            LEFT JOIN (
                SELECT question_id, COUNT(*) AS num
                FROM question_biz
                GROUP BY question_id
            ) ref ON ref.question_id = q.id
            ${ew.customSqlSegment}
            """)
    Page<Question> selectPageByUsage(Page<Question> page,
                                     @Param(Constants.WRAPPER) LambdaQueryWrapper<Question> filters);

}

