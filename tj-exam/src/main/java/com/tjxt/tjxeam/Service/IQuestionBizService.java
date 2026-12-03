package com.tjxt.tjxeam.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjmicroservice.Model.Dto.Exam.QuestionBizDTO;
import com.tjxt.tjxeam.Entity.QuestionBiz;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <p>
 * 问题和业务关联表，例如把小节id和问题id关联，一个小节下可以有多个问题 服务类
 * </p>
 */
public interface IQuestionBizService extends IService<QuestionBiz> {

    /**
     * 统计题库题目在业务中的使用次数。
     *
     * @param questionId 问题 ID
     * @return 已用次数的统计值
     */
    int countUsedTimes(Long questionId);

    /**
     * 统计题库题目在业务中的使用次数。
     *
     * @param qIds q ID 集合
     * @return 本次操作汇总得到的键值结果
     */
    Map<Long, Integer> countUsedTimes(Set<Long> qIds);

    /**
     * 按业务 ID查询问题 ID列表。
     *
     * @param bizId 业务 ID
     * @return 问题业务列表
     */
    List<QuestionBizDTO> queryQuestionIdsByBizId(Long bizId);

    /**
     * 按业务 ID列表查询问题 ID列表。
     *
     * @param bizIds 业务 ID 集合
     * @return 问题业务列表
     */
    List<QuestionBizDTO> queryQuestionIdsByBizIds(List<Long> bizIds);

    /**
     * 批量保存业务与题目的关联。
     *
     * @param qbs 业务对象与题目的关联列表
     */
    void saveQuestionBizInfoBatch(List<QuestionBizDTO> qbs);

    /**
     * 按业务 ID列表查询问题分值。
     *
     * @param bizIds 业务 ID 集合
     * @return 本次操作汇总得到的键值结果
     */
    Map<Long, Integer> queryQuestionScoresByBizIds(Iterable<Long> bizIds);
}

