package com.tjxt.tjxeam.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 「我的考试」分页查询条件。
 *
 * <p>只继承通用分页参数（pageNo / pageSize）：列表固定是「当前登录用户 + 已交卷」，
 * 用户id来自上下文、交卷状态由业务写死，都不允许前端传，所以这里没有额外字段。
 * 单独建类而不是直接用 PageQuery，是为了跟本模块的 QuestionPageQuery 保持一致，
 * 后续要加筛选条件（例如按课程、按考试类型）时不必再改接口签名。</p>
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "我的考试记录分页查询条件")
public class ExamRecordPageQuery extends PageQuery {

}
