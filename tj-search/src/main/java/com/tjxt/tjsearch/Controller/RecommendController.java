package com.tjxt.tjsearch.Controller;

import com.tjxt.tjsearch.Model.Vo.CourseVO;
import com.tjxt.tjsearch.Service.ISearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 课程推荐接口（门户首页三个推荐位）。
 *
 * <p>返回条数由 {@code tj.interests.top-number} 控制（见 {@code Config/InterestsProperties}）；
 * 登录用户会优先按"我的兴趣爱好"过滤，未登录则按销量/发布时间取全站 TopN。</p>
 */
@Tag(name = "课程推荐相关接口", description = "首页推荐位接口")
@RestController
@RequestMapping("/v2/recommend")
@RequiredArgsConstructor
public class RecommendController {

    private final ISearchService searchService;

    /**
     * 精品好课：按销量倒序
     *
     * @return 课程列表
     */
    @Operation(summary = "精品好课接口")
    @GetMapping("/best")
    public List<CourseVO> queryBestTopN(){
        return searchService.queryBestTopN();
    }

    /**
     * 新课推荐：按发布时间倒序
     *
     * @return 课程列表
     */
    @Operation(summary = "新课推荐接口")
    @GetMapping("/new")
    public List<CourseVO> queryNewTopN(){
        return searchService.queryNewTopN();
    }

    /**
     * 精品公开课：只看免费课，按销量倒序
     *
     * @return 课程列表
     */
    @Operation(summary = "精品公开课接口")
    @GetMapping("/free")
    public List<CourseVO> queryFreeTopN(){
        return searchService.queryFreeTopN();
    }
}
