package com.tjxt.tjaigc.Service;

import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeItemDTO;
import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeSuggestionDTO;

import java.util.List;

/**
 * 主观题 AI 辅助批阅服务：根据题干、参考答案、解析与学员作答给出建议得分和评语。
 * <p>仅生成参考建议，不直接修改任何考试成绩；最终成绩必须由教师人工确认后提交。</p>
 */
public interface ISubjectiveGradingService {

    /**
     * 批量生成主观题建议分与参考评语。
     *
     * @param items 待评估的主观题列表
     * @return 按入参顺序返回每道题的建议分与评语
     * @throws Exception 模型未配置、额度不足或调用失败时抛出
     */
    List<SubjectiveGradeSuggestionDTO> grade(List<SubjectiveGradeItemDTO> items) throws Exception;
}
