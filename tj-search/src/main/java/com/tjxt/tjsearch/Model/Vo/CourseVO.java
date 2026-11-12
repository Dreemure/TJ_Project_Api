package com.tjxt.tjsearch.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 课程搜索结果 VO（用户端展示用）。
 *
 * <p>字段与老项目 {@code com.tianji.search.domain.vo.CourseVO} 一一对应，
 * {@link #EXCLUDE_FIELDS} 也照抄 —— 它是 {@code _source} 过滤字段列表，
 * 用来把"索引里有、但前端不需要"的字段（分类id、是否免费、发布时间、类型、状态、评分）
 * 在 ES 侧就排除掉，减少网络与反序列化开销。</p>
 */
@Data
@Schema(description = "课程信息")
public class CourseVO {
    @Schema(description = "课程id", example = "1")
    private Long id;
    @Schema(description = "课程名称", example = "Java")
    private String name;
    @Schema(description = "课程价格，单位分", example = "32900")
    private Long price;
    /**
     * 老师名字。
     * <p>注意：ES 文档里 {@code teacher} 存的是<b>老师id</b>；第一轮查询反序列化后该字段里是
     * "id 的字符串形式"，Service 会用 {@code UserGrpcClient} 查到名字后覆盖它 —— 老代码就是这套流程。</p>
     */
    @Schema(description = "老师名字", example = "张老师")
    private String teacher;
    @Schema(description = "老师头像", example = "default-user-icon.jpg")
    private String icon;
    @Schema(description = "课程时长，单位秒", example = "3280")
    private Integer duration;
    @Schema(description = "课程封面地址", example = "default-cover-url.jpg")
    private String coverUrl;
    @Schema(description = "课程章节数量", example = "25")
    private Integer sections;
    @Schema(description = "课程报名人数（销量）", example = "3920")
    private Integer sold;

    /** 不需要返回给前端的索引字段（用于 ES 的 {@code _source} excludes） */
    public static final String[] EXCLUDE_FIELDS =
            {"categoryIdLv1", "categoryIdLv2", "categoryIdLv3", "free",
                    "publishTime", "type", "status", "score"};
}
