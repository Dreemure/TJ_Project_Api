package com.tjxt.tjsearch.Entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import org.springframework.data.annotation.Id;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程索引文档（对应 Elasticsearch 索引 {@code course}）。
 *
 * <p><b>为什么放在 {@code Entity}</b>：新项目统一用 {@code Entity} 放持久化对象。本类虽然落在 ES
 * 而不是 MySQL，但同样是"一条业务数据 ↔ 一条存储记录"的映射，只是把老项目的
 * {@code com.tianji.search.domain.po.Course} 换了个包名。</p>
 *
 * <p><b>属性名就是 ES 文档字段名，一律不能改</b>：老项目 {@code CourseRepositoryImpl} 用
 * {@code JsonUtils.toJsonStr(course)} 把整个对象写进索引，文档字段名完全由本类的属性名决定
 * （{@code categoryIdLv1}、{@code publishTime}、{@code sold} …）。新项目改用 ES 官方 Java API
 * 客户端的 Jackson 序列化，映射规则一致；只要改动属性名，就会同时打断"写入索引"与
 * "按字段查询/排序"（搜索、推荐、上架同步全都依赖这些字段名）。</p>
 *
 * <p><b>关于 {@code @Id}</b>：老项目本类身上只有 Spring Data Elasticsearch 的
 * {@code org.springframework.data.annotation.Id}（<b>没有</b> {@code @Document}/{@code @Field}/
 * {@code @Setting} —— 索引名写在 {@code CourseRepository.INDEX_NAME} 常量里）。新项目改用 ES
 * 官方 Java API 客户端后，该注解不再参与任何映射，保留它是为了与老文件逐行可对照；
 * ES 文档的 {@code _id} 由 {@code CourseRepositoryImpl} 显式写入 {@code course.getId()}。</p>
 */
@Data
public class Course {
    @Id
    private Long id;
    /** 课程名称 */
    private String name;
    /** 分类id */
    private Long categoryIdLv1;
    /** 分类id2 */
    private Long categoryIdLv2;
    /** 分类id3 */
    private Long categoryIdLv3;
    /** 是否免费 */
    private Boolean free;
    /** 课程类型：1：直播课，2：录播课 */
    private Integer type;
    /** 课程销量，报名人数 */
    private Integer sold;
    /** 价格 */
    private Integer price;
    /** 课程评分 */
    private Integer score;
    /** 老师id */
    private Long teacher;
    /** 章节数量 */
    private Integer sections;
    /** 课程封面 */
    private String coverUrl;
    private LocalDateTime publishTime;

    /**
     * 三个层级的分类id（只读派生属性）。
     *
     * <p>{@code @JsonIgnore} 必须保留：本类会被 Jackson 序列化成 ES 文档，
     * 没有它就会多写一个 {@code categoryIds} 字段进索引（老项目同样用该注解屏蔽）。</p>
     */
    @JsonIgnore
    public List<Long> getCategoryIds(){
        return List.of(categoryIdLv1, categoryIdLv2, categoryIdLv3);
    }
}
