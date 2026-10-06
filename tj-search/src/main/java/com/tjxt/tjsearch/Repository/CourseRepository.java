package com.tjxt.tjsearch.Repository;

import com.tjxt.tjsearch.Entity.Course;

import java.util.List;
import java.util.Optional;

/**
 * 课程索引（ES 索引 {@code course}）的读写接口。
 *
 * <p>索引名、字段名常量全部沿用老项目 {@code com.tianji.search.repository.CourseRepository} 的取值 ——
 * 它们同时是"ES 文档字段名"和"查询 DSL 里的字段引用"，改一个就会让写入与查询对不上。</p>
 *
 * <p>老项目该接口的实现基于 {@code RestHighLevelClient}（ES 7 的 High Level REST Client），
 * 新项目 pom 里只有 ES 8 的官方客户端 {@code co.elastic.clients:elasticsearch-java}，
 * 因此实现改为 {@code ElasticsearchClient}（方法签名与语义保持不变，见 {@code CourseRepositoryImpl}）。</p>
 */
public interface CourseRepository{
    /** 索引名：与 Canal 同步（{@code docker/canal-adapter/es7/course.yml}）以及 tj-course 使用的一致 */
    String INDEX_NAME = "course";
    /** 默认搜索字段：按课程名搜索 */
    String DEFAULT_QUERY_NAME = "name";
    String CATEGORY_ID_LV1 = "categoryIdLv1";
    String CATEGORY_ID_LV2 = "categoryIdLv2";
    String CATEGORY_ID_LV3 = "categoryIdLv3";
    String PUBLISH_TIME = "publishTime";
    String FREE = "free";
    String STATUS = "status";
    String TYPE = "type";
    String UPDATE_TIME = "updateTime";
    String SOLD = "sold";

    /**
     * <h1>更新sold的脚本</h1>
     * <pre>
     * {
     *   "script": {
     *     "lang": "painless",
     *     "source": "ctx._source.sold += params.count"
     *   }
     * }
     * </pre>
     * <p>老项目用"已存储脚本"（STored script，id = {@link #INCREMENT_SOLD_SCRIPT_ID}）执行这段逻辑。
     * 仓库里<b>没有任何地方注册这个脚本</b>（全仓库搜索 {@code increment_sold} 只有这里一处声明），
     * 也就是说老实现依赖人工在 ES 上创建脚本，缺了就 404。新实现改用<b>等价的内联脚本</b>
     * （painless 源码与上面完全一致、参数名也一致），语义不变但不再依赖外部前置条件；
     * 常量保留下来是为了保留"脚本 id / 参数名"这一约定，便于后续真要用存储脚本时对照。</p>
     */
    String INCREMENT_SOLD_SCRIPT_ID = "increment_sold";
    String INCREMENT_SOLD_SCRIPT_PARAM = "count";

    /** 新增/覆盖一个课程文档（按 id 幂等写入） */
    void save(Course course);

    /** 按 id 删除文档 */
    void deleteById(Long courseId);

    /** 按 id 查询文档 */
    Optional<Course> findById(Long courseId);

    /**
     * 局部更新指定字段。
     *
     * @param courseId 课程id
     * @param docs     字段-值对（{@code "status", 2}），或直接给一个 {@code Map<String, Object>}
     */
    void updateById(Long courseId, Object... docs);

    /** 按 painless 脚本把某个数值字段自增/自减（{@code ctx._source.<field> += params.count}） */
    void increment(Long courseId, String field, int amount);

    /** 批量把 sold 增加 amount（订单支付 +1 / 退款 -1） */
    void incrementSold(List<Long> courseIds, int amount);

    /** 批量写入（索引初始化/重建时使用） */
    void saveAll(List<Course> list);

    /** 批量删除（课程批量下架时使用） */
    void deleteByIds(List<Long> courseIds);
}
