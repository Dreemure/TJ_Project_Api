package com.tjxt.tjxeam.Constats;

/**
 * 集中定义题库相关的业务错误。
 */
public interface ExamErrorInfo {

    String QUESTION_NOT_EXISTS = "题目不存在";

    String SECTION_ID_REQUIRED = "小节id不能为空，无法获取练习题";

    String EXAM_RECORD_NOT_EXISTS = "考试记录不存在";

    String EXAM_RECORD_COMMITTED = "本次作答已交卷，请勿重复提交";

    String NOT_YOUR_EXAM_RECORD = "无权操作他人的考试记录";

    String USER_NOT_LOGIN = "登录状态已失效，请重新登录";

    String EXAM_RECORD_UNCOMMITTED = "该考试尚未交卷，无法批阅";

    String EXAM_RECORD_NOT_PENDING_REVIEW = "该考试记录不是待批阅状态，可能已被批阅";

    String NO_SUBJECTIVE_QUESTIONS = "该试卷不包含主观题，无需人工批阅";

    String REVIEW_DETAILS_REQUIRED = "请提供所有主观题的批阅结果";

    String REVIEW_DETAIL_NOT_SUBJECTIVE = "只能对本次考试中的主观题进行人工批阅";

    String REVIEW_SCORE_OUT_OF_RANGE = "批阅得分必须在 0 到该题满分之间";

    String REVIEW_INCOMPLETE = "存在未批阅的主观题，请全部打分后再提交";

    String REVIEW_DUPLICATE_DETAIL = "同一主观题请勿重复提交打分";

}
