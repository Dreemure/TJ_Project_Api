package com.tjxt.tjxeam.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjmicroservice.Model.Dto.Exam.QuestionDTO;
import com.tjxt.tjxeam.Entity.Question;
import com.tjxt.tjxeam.Model.Dto.QuestionFormDTO;
import com.tjxt.tjxeam.Model.Query.QuestionPageQuery;
import com.tjxt.tjxeam.Model.Vo.QuestionDetailVO;
import com.tjxt.tjxeam.Model.Vo.QuestionPageVO;

import java.util.List;
import java.util.Map;

/**
 * <p>
 * 题目 服务类
 * </p>
 */
public interface IQuestionService extends IService<Question> {

    /**
     * 新增问题。
     *
     * @param questionFormDTO 调用方传入的问题表单数据
     */
    void addQuestion(QuestionFormDTO questionFormDTO);

    /**
     * 更新问题。
     *
     * @param questionDTO 调用方传入的问题表单数据
     */
    void updateQuestion(QuestionFormDTO questionDTO);

    /**
     * 按指定 ID删除问题。
     *
     * @param id 问题 ID
     */
    void deleteQuestionById(Long id);

    /**
     * 按分页查询问题。
     *
     * @param query 分页和筛选条件
     * @return 问题分页的分页结果
     */
    PageDTO<QuestionPageVO> queryQuestionByPage(QuestionPageQuery query);

    /**
     * 按指定 ID查询问题明细。
     *
     * @param id 问题 ID
     * @return 问题明细
     */
    QuestionDetailVO queryQuestionDetailById(Long id);

    /**
     * 按ID列表查询问题。
     *
     * @param ids 待处理的ID集合
     * @return 问题列表
     */
    List<QuestionDTO> queryQuestionByIds(List<Long> ids);

    /**
     * 统计指定创建人维护的题库题目数量。
     *
     * @param createrIds 创建人 ID 集合
     * @return 本次操作汇总得到的键值结果
     */
    Map<Long, Integer> countQuestionNumOfCreater(List<Long> createrIds);

    /**
     * 按业务ID查询问题。
     *
     * @param bizId 业务 ID
     * @return 问题列表
     */
    List<QuestionDTO> queryQuestionByBizId(Long bizId);

    /**
     * 检查名称是否有效（不存在返回 true，已存在返回 false）。
     *
     * @param name 传入的名称
     * @return 满足该校验条件时为 {@code true}
     */
    default Boolean checkNameValid(String name) {
        return checkNameValid(name, null);
    }

    /**
     * 检查名称是否有效，编辑场景可传 {@code excludeId} 排除自身。
     *
     * @param name      题目名称
     * @param excludeId 可选，编辑时排除的题目 ID
     * @return 名称可用返回 {@code true}，已存在返回 {@code false}
     */
    Boolean checkNameValid(String name, Long excludeId);

    /**
     * 查询问题分值。
     *
     * @param ids 待处理的ID集合
     * @return 本次操作汇总得到的键值结果
     */
    Map<Long, Integer> queryQuestionScores(List<Long> ids);
}

