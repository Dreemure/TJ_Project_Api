package com.tjxt.tjlearning.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjlearning.Entity.InteractionQuestion;
import com.tjxt.tjlearning.Model.Dto.QuestionFormDTO;
import com.tjxt.tjlearning.Model.Query.QuestionAdminPageQuery;
import com.tjxt.tjlearning.Model.Query.QuestionPageQuery;
import com.tjxt.tjlearning.Model.Vo.QuestionAdminVO;
import com.tjxt.tjlearning.Model.Vo.QuestionVO;

/**
 * <p>
 * 互动提问的问题表 服务类
 * </p>
 */
public interface IInteractionQuestionService extends IService<InteractionQuestion> {

    /**
     * 保存问题。
     *
     * @param questionDTO 调用方传入的问题表单数据
     */
    void saveQuestion(QuestionFormDTO questionDTO);

    /**
     * 分页查询问题。
     *
     * @param query 分页和筛选条件
     * @return 问题的分页结果
     */
    PageDTO<QuestionVO> queryQuestionPage(QuestionPageQuery query);

    /**
     * 按指定 ID查询问题。
     *
     * @param id 课程问答 ID
     * @return 问题
     */
    QuestionVO queryQuestionById(Long id);

    /**
     * 按管理端条件分页查询课程问答。
     *
     * @param query 分页和筛选条件
     * @return 问题管理端的分页结果
     */
    PageDTO<QuestionAdminVO> queryQuestionPageAdmin(QuestionAdminPageQuery query);

    /**
     * 按管理端范围查询指定课程问答。
     *
     * @param id 课程问答 ID
     * @return 问题管理端
     */
    QuestionAdminVO queryQuestionByIdAdmin(Long id);

    /**
     * 修改指定课程问题的隐藏状态。
     *
     * @param id 课程问答 ID
     * @param hidden 是否隐藏
     */
    void hiddenQuestion(Long id, Boolean hidden);

    /**
     * 更新问题。
     *
     * @param id 课程问答 ID
     * @param questionDTO 调用方传入的问题表单数据
     */
    void updateQuestion(Long id, QuestionFormDTO questionDTO);

    /**
     * 按指定 ID删除课程问答。
     *
     * @param id 课程问答 ID
     */
    void deleteById(Long id);
}
