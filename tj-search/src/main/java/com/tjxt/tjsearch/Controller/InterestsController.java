package com.tjxt.tjsearch.Controller;

import com.tjxt.tjmicroservice.Model.Dto.Course.CategoryBasicDTO;
import com.tjxt.tjsearch.Model.Vo.CourseVO;
import com.tjxt.tjsearch.Service.IInterestsService;
import com.tjxt.tjsearch.Service.ISearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * <p>
 * 用户兴趣表，保存感兴趣的二级分类id 前端控制器
 * </p>
 *
 * <p><b>依赖替换</b>：老项目返回的 {@code com.tianji.api.dto.course.CategoryBasicDTO}
 * 在新项目对应 {@code com.tjxt.tjmicroservice.Model.Dto.Course.CategoryBasicDTO}（字段一致：id/name/parentId）。</p>
 *
 * <p><b>鉴权</b>：老项目在 bootstrap.yml 里用 {@code tj.auth.resource.includeLoginPaths}
 * 把 {@code /interests/**} 标成"必须登录"；新项目默认就是"未放行的路径都要登录"
 * （网关 + {@code UserContextFilter} 解析 userId），所以这里不需要额外配置，
 * 且 {@code UserContext.getUser()} 能拿到值。</p>
 */
@Tag(name = "课程推荐相关接口", description = "兴趣爱好与分类推荐接口")
@RestController
@RequestMapping("/v2/interests")
@RequiredArgsConstructor
public class InterestsController {

    private final IInterestsService interestsService;
    private final ISearchService searchService;

    /**
     * 新增（覆盖）当前用户的兴趣爱好
     *
     * @param interestedIds 感兴趣的二级分类id集合
     */
    @Operation(summary = "新增兴趣爱好")
    @PostMapping
    public void saveMyInterests(
            @Parameter(description = "感兴趣的二级分类id集合") @RequestParam("interestedIds") List<Long> interestedIds){
        interestsService.saveInterests(interestedIds);
    }

    /**
     * 查询当前用户的兴趣爱好明细
     *
     * @return 分类basic列表
     */
    @Operation(summary = "查询我的兴趣爱好")
    @GetMapping
    public List<CategoryBasicDTO> queryMyInterests(){
        return interestsService.queryMyInterests();
    }

    /**
     * 根据二级分类id查询课程TOP10
     *
     * @param cateLv2Id 二级分类id
     * @return 课程列表
     */
    @Operation(summary = "根据二级分类id查询课程TOP10")
    @GetMapping("/{id}/courses")
    public List<CourseVO> queryCourseByCateId(
            @Parameter(description = "二级分类id", required = true) @PathVariable("id") Long cateLv2Id){
        return searchService.queryCourseByCateId(cateLv2Id);
    }
}
