package com.tjxt.tjremark.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjremark.Entity.LikedRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 点赞记录表 Mapper 接口
 * </p>
 *
 * <p>点赞记录只有单表增删查，全部由 {@link BaseMapper} 提供，不需要自定义 SQL。
 * 之所以仍然保留 {@code resources/mapper/LikedRecordMapper.xml}（只有 resultMap），
 * 是为了与 tj-user 的写法一致：把列名 ↔ 属性的映射显式写出来，
 * 后面真要加自定义 SQL 时不用再新建文件。</p>
 *
 * <p>{@code @Mapper} 与启动类的 {@code @MapperScan("com.tjxt.tjremark.Mapper")} 是双保险：
 * 前者让接口即使被单独扫描也能注册，后者把扫描范围**收敛到本包**，
 * 避免 MyBatis-Plus 的自动扫描把 {@code Service} 包下的接口也注册成 Mapper
 * （那会与 {@code *ServiceImpl} 形成同类型双 Bean，启动直接失败）。</p>
 */
@Mapper
public interface LikedRecordMapper extends BaseMapper<LikedRecord> {

}
