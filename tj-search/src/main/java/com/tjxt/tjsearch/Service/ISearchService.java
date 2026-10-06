package com.tjxt.tjsearch.Service;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjsearch.Model.Query.CoursePageQuery;
import com.tjxt.tjsearch.Model.Vo.CourseVO;

import java.util.List;

/**
 * 课程搜索服务。
 *
 * <p>职责：用户端课程搜索（分页/高亮）、推荐位（精品好课/新课/公开课）、按分类查 TopN，
 * 以及 gRPC 接口 {@code QueryCoursesIdByName} 背后的"按课程名查 id"能力。</p>
 */
public interface ISearchService {

    /** 根据二级分类id查询课程 TopN（分类页用） */
    List<CourseVO> queryCourseByCateId(Long cateLv2Id);

    /** 精品好课：按销量倒序 */
    List<CourseVO> queryBestTopN();

    /** 新课推荐：按发布时间倒序 */
    List<CourseVO> queryNewTopN();

    /** 精品公开课：只看免费课，按销量倒序 */
    List<CourseVO> queryFreeTopN();

    /** 用户端课程搜索（分页 + 关键字高亮） */
    PageDTO<CourseVO> queryCoursesForPortal(CoursePageQuery query);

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
