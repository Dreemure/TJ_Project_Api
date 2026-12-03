package com.tjxt.tjsearch.Controller;

import com.tjxt.tjsearch.Model.Vo.TrendingItemVO;
import com.tjxt.tjsearch.Service.ISearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 站点搜索接口（首页搜索框的"热门搜索"下拉）。
 *
 * <p>返回条数与打标阈值由 {@code tj.trending.*} 控制
 * （见 {@code Config/TrendingProperties}）。</p>
 *
 * <p><b>与 {@code RecommendController} 的分工</b>：那边是"推荐几门课"（返回课程的完整卡片信息），
 * 这边是"给几个可以点的搜索词"（只返回排名 + 词 + 标记）。
 * 两者的消费方与字段需求都不同，所以是两个接口而不是一个接口加参数。</p>
 *
 * <p><b>为什么路径不带 {@code v2} 前缀之外的版本处理</b>：网关路由是
 * {@code Path=/search/** + StripPrefix=1}，所以外部访问是 {@code /search/v2/search/trending}。</p>
 */
@Tag(name = "站点搜索相关接口", description = "首页搜索框下拉用")
@RestController
@RequestMapping("/v2/search")
@RequiredArgsConstructor
public class SearchController {

    private final ISearchService searchService;

    /**
     * 热门搜索词。
     *
     * <p>无需登录：首页对所有人可见，热搜也不含用户数据（纯按销量排序）。</p>
     * @return trending条目列表
     */
    @Operation(summary = "热门搜索词接口")
    @GetMapping("/trending")
    public List<TrendingItemVO> queryTrending() {
        return searchService.queryTrendingItems();
    }
}
