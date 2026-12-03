package com.tjxt.tjsearch.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjmicroservice.Model.Dto.Course.CategoryBasicDTO;
import com.tjxt.tjsearch.Entity.Interests;

import java.util.List;

/**
 * <p>
 * 用户兴趣表，保存感兴趣的二级分类id 服务类
 * </p>
 */
public interface IInterestsService extends IService<Interests> {

    /**
     * 保存当前登录用户的兴趣爱好（空集合 = 清空）
     *
     * @param interestedIds interested ID 集合
     */
    void saveInterests(List<Long> interestedIds);

    /**
     * 查询当前登录用户的兴趣爱好（分类明细，走 SDK 的分类缓存）
     *
     * @return 分类basic列表
     */
    List<CategoryBasicDTO> queryMyInterests();

    /**
     * 查询当前登录用户的兴趣爱好id
     *
     * @return 当前用户interests的 ID 集合
     */
    List<Long> queryMyInterestsIds();
}
