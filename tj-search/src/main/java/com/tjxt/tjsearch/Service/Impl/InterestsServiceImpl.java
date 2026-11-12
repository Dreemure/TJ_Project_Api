package com.tjxt.tjsearch.Service.Impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Cache.CategoryCache;
import com.tjxt.tjmicroservice.Model.Dto.Course.CategoryBasicDTO;
import com.tjxt.tjsearch.Entity.Interests;
import com.tjxt.tjsearch.Mapper.InterestsMapper;
import com.tjxt.tjsearch.Service.IInterestsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * <p>
 * 用户兴趣表，保存感兴趣的二级分类id 服务实现类
 * </p>
 *
 * <p><b>与老项目的差异（依赖替换）</b>：老项目注入 {@code com.tianji.api.cache.CategoryCache}，
 * 新项目对应 SDK 的 {@code com.tjxt.tjmicroservice.Cache.CategoryCache}
 * （内部用 {@code CourseGrpcClient} 调课程服务取分类并做 Caffeine 缓存），
 * {@code queryCategoryByIds} 的签名与返回类型完全一致。</p>
 */
@Service
@RequiredArgsConstructor
public class InterestsServiceImpl extends ServiceImpl<InterestsMapper, Interests> implements IInterestsService {

    private final CategoryCache categoryCache;

    @Override
    public void saveInterests(List<Long> interestedIds) {
        // 1.获取当前用户
        Long userId = UserContext.getUser();
        String ids = CollUtils.joinIgnoreNull(interestedIds, ",");
        if(StringUtils.isBlank(ids)){
            // 说明没有兴趣爱好，直接删除
            removeById(userId);
            return;
        }
        // 2.封装数据（主键就是用户id，不是自增列）
        Interests interests = new Interests();
        interests.setId(userId);
        interests.setInterests(CollUtils.join(interestedIds, ","));
        // 3.保存
        saveOrUpdate(interests);
    }

    @Override
    public List<CategoryBasicDTO> queryMyInterests() {
        // 1.获取兴趣爱好id
        List<Long> ids = queryMyInterestsIds();
        // 2.获取缓存结果
        return categoryCache.queryCategoryByIds(ids);
    }

    @Override
    public List<Long> queryMyInterestsIds() {
        // 1.获取当前用户
        Long userId = UserContext.getUser();
        // 2.查询兴趣爱好
        Interests interests = getById(userId);
        if (interests == null || StringUtils.isBlank(interests.getInterests())) {
            return CollUtils.emptyList();
        }
        // 3.获取分类信息
        String[] ids = interests.getInterests().split(",");
        if (ids.length == 0) {
            return CollUtils.emptyList();
        }
        try {
            // 4.转换并返回
            return Arrays.stream(ids).map(Long::valueOf).collect(Collectors.toList());
        } catch (Exception e) {
            // 5.数据转换异常，返回空
            return CollUtils.emptyList();
        }
    }
}
