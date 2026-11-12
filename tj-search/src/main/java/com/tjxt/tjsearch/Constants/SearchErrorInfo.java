package com.tjxt.tjsearch.Constants;

/**
 * 搜索服务的业务错误提示常量。
 *
 * <p>职责：集中管理 tj-search 特有的异常文案，避免散落在 Repository/Service 里硬编码；
 * 通用文案（如"服务器内部错误""请求参数不合法"）统一取
 * {@code com.tjxt.tjcommon.Constants.ErrorInfo.Msg}，不要在这里重复定义。</p>
 *
 * <p>命名与取值与老项目 {@code com.tianji.search.constants.SearchErrorInfo} 完全一致
 * （常量名是 Repository 里 {@code CommonException(SAVE_COURSE_ERROR, e)} 的直接引用点，改名没有收益）。</p>
 */
public interface SearchErrorInfo {

    /** 更新课程索引（状态/字段）失败 */
    String UPDATE_COURSE_STATUS_ERROR = "更新课程状态异常";
    /** 新增（写入）课程索引失败 */
    String SAVE_COURSE_ERROR = "新增课程索引异常";
    /** 查询课程索引失败 */
    String QUERY_COURSE_ERROR = "查询课程异常";
    /** 教师信息不存在（推荐/搜索接口回显老师名时使用） */
    String TEACHER_NOT_EXISTS = "教师信息不存在";
    /** 员工信息不存在 */
    String STAFF_NOT_EXISTS = "员工信息不存在";
}
