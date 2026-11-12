package com.tjxt.tjsearch.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 推荐位数量配置。
 *
 * <p>作用：决定"精品好课/新课推荐/精品公开课"三个接口返回多少条（ES 查询的 size）。</p>
 *
 * <p><b>为什么给默认值 6</b>：老项目这里是 {@code private int topNumber;}（默认 0），而
 * 老仓库（含 {@code tianji/tj-search/src/main/resources} 与本仓库的 {@code docker/nacos}）
 * <b>没有任何地方配置 {@code tj.interests.top-number}</b> —— 也就是说配置缺失时
 * {@code size(0)} 会让 ES 只回总数、不回文档，三个推荐接口全部返回空列表。
 * 新项目给一个可用的兜底值，Nacos 里配了 {@code tj.interests.top-number} 时仍然以配置为准。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.interests")
public class InterestsProperties {
    /** 推荐位返回条数 */
    private int topNumber = 6;
}
