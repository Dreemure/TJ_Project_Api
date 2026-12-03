package com.tjxt.tjsearch.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjsearch.Model.Query.CoursePageQuery;
import com.tjxt.tjsearch.Model.Vo.CourseVO;
import com.tjxt.tjsearch.Service.ICourseService;
import com.tjxt.tjsearch.Service.ISearchService;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 课程搜索接口。
 *
 * <p><b>路径为什么加 {@code /v2}</b>：新项目统一用 {@code /v2} 前缀避免与老网关路由/前端联调地址冲突，
 * 与 tj-user 的 {@code /v2/users} 保持一致。</p>
 *
 * <p><b>返回值为什么是裸类型</b>：项目里 {@code WrapperResponseBodyAdvice} 会在网关请求链路上
 * 自动把非 {@code R} 的返回值包成 {@code R<T>}，Controller 不需要（也不应该）自己包。</p>
 *
 * <p>接口与老项目 {@code com.tianji.search.controller.CourseController} 一一对应，
 * 注解从 springfox（{@code @Api/@ApiOperation/@ApiParam/@ApiIgnore}）换成 springdoc
 * （{@code @Tag/@Operation/@Parameter/@Hidden}）。</p>
 */
@Tag(name = "课程搜索接口", description = "课程搜索相关接口")
@RestController
@RequestMapping("/v2/courses")
@RequiredArgsConstructor
public class CourseController {

    private final ISearchService searchService;
    private final ICourseService courseService;

    /**
     * 用户端课程搜索（分页 + 关键字高亮）
     *
     * @param query 分页和筛选条件
     * @return 课程的分页结果
     */
    @Operation(summary = "用户端课程搜索接口")
    @GetMapping("/portal")
    public PageDTO<CourseVO> queryCoursesForPortal(CoursePageQuery query){
        return searchService.queryCoursesForPortal(query);
    }

    /**
     * 按课程名查课程id（内部接口：老项目 {@code @ApiIgnore} 不对外暴露文档，
     * 现在由 gRPC 的 {@code SearchService.QueryCoursesIdByName} 承担同类能力，HTTP 入口保留兼容）。
     * @param keyword 搜索关键字
     * @return 课程的 ID 集合
     */
    @Hidden
    @GetMapping("/name")
    public List<Long> queryCoursesIdByName(
            @Parameter(description = "搜索关键字", required = true) @RequestParam("keyword") String keyword){
        return searchService.queryCoursesIdByName(keyword);
    }

    /**
     * 补偿接口：处理指定课程上架失败（索引没写成功）的情况
     *
     * @param courseIds 课程id集合
     */
    @Operation(summary = "处理指定课程上架失败的问题")
    @PostMapping("/up")
    public void handleCoursesUp(
            @Parameter(description = "课程id集合") @RequestParam("courseIds") List<Long> courseIds) {
        for (Long courseId : courseIds) {
            courseService.handleCourseUp(courseId);
        }
    }

    /**
     * 补偿接口：处理指定课程下架失败（索引没删干净）的情况
     *
     * @param courseIds 课程id集合
     */
    @Operation(summary = "处理指定课程下架失败的问题")
    @PostMapping("/down")
    public void handleCoursesDown(
            @Parameter(description = "课程id集合") @RequestParam("courseIds") List<Long> courseIds) {
        // 老代码把这个"批量删除"调用写在了 for 循环里（同一批 id 被重复删 courseIds.size() 次），
        // 这里按方法语义只调用一次；行为等价、少发 N-1 次 ES bulk 请求。
        courseService.handleCourseDeletes(courseIds);
    }
}
