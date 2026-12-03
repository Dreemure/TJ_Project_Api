package com.tjxt.tjxeam.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjmicroservice.Model.Dto.IdAndNumDTO;
import com.tjxt.tjxeam.Entity.QuestionBiz;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * <p>
 * 问题和业务关联表，例如把小节id和问题id关联，一个小节下可以有多个问题 Mapper 接口
 * </p>
 */
public interface QuestionBizMapper extends BaseMapper<QuestionBiz> {

    /**
     * 按业务ID列表统计问题分值。
     *
     * @param bizIds 业务 ID 集合
     * @return ID与num列表
     */
    @Select("""
            <script>
            SELECT qb.biz_id AS id, SUM(q.score) AS num
            FROM question_biz qb JOIN question q ON q.id = qb.question_id
            WHERE qb.biz_id IN
            <foreach collection="bizIds" item="id" open="(" separator="," close=")">
                #{id}
            </foreach>
            GROUP BY qb.biz_id
            </script>
            """)
    List<IdAndNumDTO> countQuestionScoresByBizIds(@Param("bizIds") Iterable<Long> bizIds);

    /**
     * 统计题库题目的业务使用次数。
     *
     * @param qIds q ID 集合
     * @return ID与num列表
     */
    @Select("""
            <script>
            SELECT question_id AS id, COUNT(*) AS num
            FROM question_biz
            WHERE question_id IN
            <foreach collection="qIds" item="id" open="(" separator="," close=")">
                #{id}
            </foreach>
            GROUP BY question_id
            </script>
            """)
    List<IdAndNumDTO> countUsedTimes(@Param("qIds") Iterable<Long> qIds);
}

