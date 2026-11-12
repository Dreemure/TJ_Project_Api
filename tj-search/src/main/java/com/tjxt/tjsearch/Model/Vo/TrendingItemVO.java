package com.tjxt.tjsearch.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 首页搜索框"热门搜索"里的一条。
 *
 * <p><b>为什么单独建一个 VO 而不是复用 {@link CourseVO}</b>：这个接口的消费方是搜索框下拉，
 * 它需要的是「一个可以点的词 + 排第几 + 要不要打标」，不是一门课的完整信息。
 * 复用 {@code CourseVO} 会把 detail 字段（价格、封面、时长…）一并塞给前端，
 * 而那些字段在这个场景里没有用；将来课程 VO 改字段也会莫名其妙地影响这一个下拉。</p>
 *
 * <p><b>`name` 保证是纯文本</b>：搜索接口会把 ES 高亮标签（{@code <em>}）拼进课程名，
 * 而这里是<b>给用户点的词</b>，不能带标签 —— 否则前端要么显示成字面量尖括号，
 * 要么得用 {@code v-html} 渲染一段来自索引的内容（XSS 面）。见
 * {@code SearchServiceImpl#queryTrendingKeywords} 的实现说明。</p>
 */
@Data
@Schema(description = "热门搜索词")
public class TrendingItemVO {

    /** 排名，从 1 开始（前端直接显示序号） */
    @Schema(description = "排名，从 1 开始")
    private Integer rank;

    /** 课程 id（点击热门词也可以直接进课程详情；雪花号，已按字符串返回） */
    @Schema(description = "课程 id")
    private String id;

    /** 搜索关键词（= 课程名，纯文本，不含高亮标签） */
    @Schema(description = "搜索关键词")
    private String name;

    /**
     * 是否打「热」标。
     *
     * <p>口径：销量达到 {@code tj.trending.hot-threshold}（默认 500）——
     * 也就是"这门课确实有人在买"，而不是"排在前 3 名"。
     * 用固定阈值而不是名次，是因为名次会随课程总数变化：
     * 课程少的时候前 3 名可能一门都没人买，那时打「热」标就是误导。</p>
     */
    @Schema(description = "是否热门（销量达到阈值）")
    private Boolean hot;

    /**
     * 是否打「新」标。
     *
     * <p>口径：发布时间在 {@code tj.trending.new-within-days}（默认 30）天以内。
     * 上架时间取 {@code publishTime}，为空视为"不新"（宁可少打标，不要给旧课打错标）。</p>
     */
    @Schema(description = "是否新品（最近 N 天内发布）")
    private Boolean fresh;
}
