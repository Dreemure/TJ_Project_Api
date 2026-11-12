package com.tjxt.tjremark.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjremark.Entity.LikedRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * 点赞记录 Mapper，基础操作无需 XML。
 */
@Mapper
public interface LikedRecordMapper extends BaseMapper<LikedRecord> {

}
