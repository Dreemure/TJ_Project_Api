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

    void saveQuestion(QuestionFormDTO questionDTO);

    PageDTO<QuestionVO> queryQuestionPage(QuestionPageQuery query);

    QuestionVO queryQuestionById(Long id);

    PageDTO<QuestionAdminVO> queryQuestionPageAdmin(QuestionAdminPageQuery query);

    QuestionAdminVO queryQuestionByIdAdmin(Long id);

    void hiddenQuestion(Long id, Boolean hidden);

    void updateQuestion(Long id, QuestionFormDTO questionDTO);

    void deleteById(Long id);
}
