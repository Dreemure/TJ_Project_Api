package com.tjxt.tjsearch.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import com.tjxt.tjcommon.Utils.DateUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

/**
 * 课程搜索条件。
 *
 * <p>继承新项目的 {@link PageQuery}（{@code com.tjxt.tjcommon.Model.Response.PageQuery}），
 * 而不是老项目的 {@code com.tianji.common.domain.query.PageQuery}；两者都提供
 * {@code pageNo/pageSize/isAsc/sortBy} 与 {@code from()}，语义一致。</p>
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "课程搜索条件")
public class CoursePageQuery extends PageQuery {

    @Schema(description = "搜索关键字", example = "Redis")
    private String keyword;
    @Schema(description = "课程1级分类id", example = "1")
    private Long categoryIdLv1;
    @Schema(description = "课程2级分类id", example = "1")
    private Long categoryIdLv2;
    @Schema(description = "课程3级分类id", example = "1")
    private Long categoryIdLv3;
    @Schema(description = "售卖模式，true：免费，false：收费", example = "true")
    private Boolean free;
    /**
     * 课程状态：1-待上架，2-已上架，3-已下架，4-已完结。
     * <p>与老项目一样，这个字段<b>没有</b>参与 ES 查询：{@code course} 索引里没有 status 字段
     * （索引数据来自 tj-course 上架写入 + Canal 同步，索引只收录"已在架上"的课程），
     * 保留它是为了保持入参结构不变。</p>
     */
    @Schema(description = "课程状态，1：待上架，2：已上架，3：已下架，4：已完结", example = "1")
    private Integer status;
    @Schema(description = "课程类型，1-录播，2-直播", example = "1")
    private Integer type;
    @Schema(description = "更新时间区间的开始时间", example = "2022-7-18 19:52:36")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime beginTime;
    @DateTimeFormat(pattern = DateUtils.DEFAULT_DATE_TIME_FORMAT)
    @Schema(description = "更新时间区间的结束时间", example = "2022-7-18 19:52:36")
    private LocalDateTime endTime;
}
