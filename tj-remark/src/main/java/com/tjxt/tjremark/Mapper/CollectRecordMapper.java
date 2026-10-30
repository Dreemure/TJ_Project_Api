package com.tjxt.tjremark.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjremark.Entity.CollectRecord;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 收藏记录表 Mapper 接口
 * </p>
 *
 * <p>收藏记录只有单表增删查（以及"按用户分页"），全部由 {@link BaseMapper} 提供，
 * 不需要自定义 SQL。仍然保留 {@code resources/mapper/CollectRecordMapper.xml}
 * （只有 resultMap），与 {@link LikedRecordMapper} / tj-user 的写法保持一致：
 * 把「列 → 属性」的映射显式固定下来，后面真要加自定义 SQL 时不用再新建文件。</p>
 *
 * <p>{@code @Mapper} 与启动类的 {@code @MapperScan("com.tjxt.tjremark.Mapper")} 是双保险：
 * 后者把扫描范围**收敛到本包**，避免 MyBatis-Plus 的自动扫描把 {@code Service} 包下的接口
 * 也注册成 Mapper（那会与 {@code *ServiceImpl} 形成同类型双 Bean，启动直接失败）。</p>
 */
@Mapper
public interface CollectRecordMapper extends BaseMapper<CollectRecord> {

}
