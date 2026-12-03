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

}
