package com.tjxt.tjsearch.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 首页搜索框"热门搜索"的配置（{@code tj.trending.*}）。
 *
 * <p><b>为什么要给默认值</b>：这三个值都会直接影响 ES 查询与打标结果，缺配置时不该让接口
 * 退化成空列表或错误打标。参照 {@link InterestsProperties} 的教训 ——
 * 老项目 {@code int} 默认 0 会让 ES 的 {@code size(0)} 永远返回空。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.trending")
public class TrendingProperties {

    /**
     * 返回多少条热搜词。
     *
     * <p>默认 10：前端是两列布局，10 条正好 5 行；再多会把下拉面板撑得比课程列表还长。</p>
     */
    private int topNumber = 10;

    /**
     * 「热」标的销量阈值。
     *
     * <p>用<b>绝对销量</b>而不是名次：名次会随课程总数漂移 ——
     * 库里只有 5 门课时，前 3 名可能一门都没人买，那时给它们打「热」标就是误导用户。
     * 绝对阈值表达的是"这门课确实有人在报名"。</p>
     */
    private int hotThreshold = 500;

    /**
     * 「新」标的时间窗口（天）。
     *
     * <p>发布时间在这个窗口内的课程打「新」标。为 0 或负数表示<b>关闭</b>「新」标
     * （前端会整块不渲染该徽标，而不是渲染一个假的）。</p>
     */
    private int newWithinDays = 30;
}
