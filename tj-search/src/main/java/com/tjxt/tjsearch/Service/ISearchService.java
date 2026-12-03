package com.tjxt.tjsearch.Service;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjsearch.Model.Query.CoursePageQuery;
import com.tjxt.tjsearch.Model.Vo.CourseVO;
import com.tjxt.tjsearch.Model.Vo.TrendingItemVO;

import java.util.List;

/**
 * 课程搜索服务。
 *
 * <p>职责：用户端课程搜索（分页/高亮）、推荐位（精品好课/新课/公开课）、按分类查 TopN、
 * 首页热门搜索词，以及 gRPC 接口 {@code QueryCoursesIdByName} 背后的"按课程名查 id"能力。</p>
 */
public interface ISearchService {

    /**
     * 根据二级分类id查询课程 TopN（分类页用）
     *
     * @param cateLv2Id 分类lv2 ID
     * @return 课程列表
     */
    List<CourseVO> queryCourseByCateId(Long cateLv2Id);

    /**
     * 精品好课：按销量倒序
     *
     * @return 课程列表
     */
    List<CourseVO> queryBestTopN();

    /**
     * 新课推荐：按发布时间倒序
     *
     * @return 课程列表
     */
    List<CourseVO> queryNewTopN();

    /**
     * 精品公开课：只看免费课，按销量倒序
     *
     * @return 课程列表
     */
    List<CourseVO> queryFreeTopN();

    /**
     * 用户端课程搜索（分页 + 关键字高亮）
     *
     * @param query 分页和筛选条件
     * @return 课程的分页结果
     */
    PageDTO<CourseVO> queryCoursesForPortal(CoursePageQuery query);

    /**
     * 首页搜索框的"热门搜索"词。
     *
     * <p>取销量最高的若干门课，把<b>课程名</b>当作搜索词返回（附排名与「热」/「新」标记）。
     * 用课程名而不是单独维护一张热搜词表：这样点进去**一定搜得到东西**，
     * 也不会出现"运营配的词在站内全无结果"这种最伤体验的情况。</p>
     *
     * @return 按销量倒序的热搜词；无数据返回空集合（前端整块不渲染）
     */
    List<TrendingItemVO> queryTrendingItems();

    /**
     * 根据课程名（短语匹配）查询课程id集合。
     *
     * <p><b>这个方法是 gRPC 契约 {@code SearchService.QueryCoursesIdByName} 的业务落点</b>：
     * {@code Grpc/SearchGrpcService} 只做协议转换，真正的 ES 查询在这里。</p>
     *
     * @param keyword 搜索关键字
     * @return 命中的课程id列表；无命中返回空集合
     */
    List<Long> queryCoursesIdByName(String keyword);
}
