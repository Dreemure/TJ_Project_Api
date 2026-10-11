package com.tjxt.tjxeam.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjxeam.Entity.ExamRecord;

/**
 * <p>
 * 考试/练习记录 Mapper 接口
 * </p>
 *
 * <p>查询条件（当前用户、已交卷、按交卷时间倒序）都能用 LambdaQuery 表达，
 * 所以不额外写 XML —— 少一个需要同步维护的 SQL 文件。</p>
 */
public interface ExamRecordMapper extends BaseMapper<ExamRecord> {

}
