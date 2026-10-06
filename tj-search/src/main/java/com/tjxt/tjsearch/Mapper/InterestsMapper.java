package com.tjxt.tjsearch.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjsearch.Entity.Interests;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 用户兴趣表，保存感兴趣的二级分类id Mapper 接口
 * </p>
 *
 * <p>只有单表增删改查，全部由 {@link BaseMapper} 提供，不需要自定义 SQL；
 * {@code resources/mapper/InterestsMapper.xml} 与老项目一样是空壳（只写 namespace），
 * 作用是把"这张表由哪个 Mapper 管"显式落在配置文件里，与 tj-user 的写法保持一致。</p>
 *
 * <p>显式加 {@link Mapper} 注解：启动类 {@code @MapperScan("com.tjxt.tjsearch.Mapper")}
 * 已经把范围收敛到本包，这里再加注解是为了让"这个接口是 Mapper"在单文件内自证，
 * 不依赖外部扫描配置。</p>
 */
@Mapper
public interface InterestsMapper extends BaseMapper<Interests> {

}
