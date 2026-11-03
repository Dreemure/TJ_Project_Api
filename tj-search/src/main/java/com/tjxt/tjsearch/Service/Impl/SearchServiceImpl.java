package com.tjxt.tjsearch.Service.Impl;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch._types.query_dsl.QueryBuilders;
import co.elastic.clients.elasticsearch.core.SearchResponse;
import co.elastic.clients.elasticsearch.core.search.Hit;
import co.elastic.clients.elasticsearch.core.search.HitsMetadata;
import co.elastic.clients.json.JsonData;
import com.alibaba.fastjson2.TypeReference;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Constants.ErrorInfo;
import com.tjxt.tjcommon.Exceptions.CommonException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Cache.CategoryCache;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.tjxt.tjsearch.Config.InterestsProperties;
import com.tjxt.tjsearch.Config.TrendingProperties;
import com.tjxt.tjsearch.Constants.SearchErrorInfo;
import com.tjxt.tjsearch.Entity.Course;
import com.tjxt.tjsearch.Model.Query.CoursePageQuery;
import com.tjxt.tjsearch.Model.Vo.CourseVO;
import com.tjxt.tjsearch.Model.Vo.TrendingItemVO;
import com.tjxt.tjsearch.Repository.CourseRepository;
import com.tjxt.tjsearch.Service.IInterestsService;
import com.tjxt.tjsearch.Service.ISearchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.tjxt.tjsearch.Repository.CourseRepository.PUBLISH_TIME;

/**
 * 课程搜索实现（ES 官方 Java API 客户端）。
 *
 * <p><b>与老项目的差异（客户端替换）</b>：老项目用 ES 7 的 {@code RestHighLevelClient} +
 * {@code QueryBuilders}/{@code SearchRequest}；新项目 pom 里只有 ES 8 官方客户端
 * {@code co.elastic.clients:elasticsearch-java}，因此每个查询改写为等价的强类型 DSL。
 * <b>查询语义（match_phrase / term / terms / range / sort / from-size / highlighter / _source excludes）
 * 与返回结构保持不变</b>。三处实现层面的等价替换：</p>
 * <ol>
 *     <li>老代码用 {@code JsonUtils.toBean(hit.getSourceAsString(), Xxx.class)} 手工反序列化，
 *         这里直接以 {@code Course}/{@code CourseVO} 作为 search 的文档类型，由
 *         {@code JacksonJsonpMapper} 完成映射（字段名不变，结果一致）；</li>
 *     <li>高亮结果：老代码 {@code HighlightField#getFragments()} 是 {@code Object[]}，
 *         新客户端是 {@code Map<String, List<String>>}，用 {@code String.join("")} 合并；</li>
 *     <li>教师姓名：Feign {@code UserClient#queryUserByIds} → gRPC {@code UserGrpcClient#queryUserByIds}
 *         （失败降级返回 null/空集合，见下面各处的判空）。</li>
 * </ol>
 *
 * <p><b>关于 {@code categoryCache}</b>：老项目本类注入了它但方法体里从未使用（真正用的是
 * {@code interestsService}），这里保留同名字段是为了与老代码可对照，不改变行为。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchServiceImpl implements ISearchService {

    private static final Duration TRENDING_TTL = Duration.ofMinutes(5);
    private static final Duration TRENDING_NULL_TTL = Duration.ofSeconds(45);
    private static final String TRENDING_CACHE_KEY = "search:trending";

    private final ElasticsearchClient esClient;

    private final IInterestsService interestsService;

    private final UserGrpcClient userGrpcClient;

    /** 分类缓存（老代码注入但未使用，保留以便对照；真正使用它的是 InterestsServiceImpl） */
    private final CategoryCache categoryCache;

    private final InterestsProperties interestsProperties;

    private final TrendingProperties trendingProperties;

    private final RedisCacheHelper cacheHelper;

    @Override
    public List<CourseVO> queryCourseByCateId(Long cateLv2Id) {
        return queryTopNByCategoryIdLv2sAndFree(
                CollUtils.singletonList(cateLv2Id), null, PUBLISH_TIME, false, 10);
    }

    @Override
    public List<CourseVO> queryBestTopN() {
        return queryTopNCourseOnMarketByFree(false, CourseRepository.SOLD);
    }

    @Override
    public List<CourseVO> queryNewTopN() {
        return queryTopNCourseOnMarketByFree(false, PUBLISH_TIME);
    }

    @Override
    public List<CourseVO> queryFreeTopN() {
        return queryTopNCourseOnMarketByFree(true, CourseRepository.SOLD);
    }

    /**
     * 推荐位的公共入口：未登录按销量/时间取 TopN；已登录优先按"我的兴趣爱好（二级分类）"过滤。
     */
    private List<CourseVO> queryTopNCourseOnMarketByFree(boolean isFree, String sortBy) {
        // 1.获取当前用户
        Long id = UserContext.getUser();
        // 2.查询课程
        List<CourseVO> courses;
        if (id == null) {
            // 3.未登录，直接查询报名人数最多的
            courses = queryTopNByCategoryIdLv2sAndFree(
                    null, isFree, sortBy, false, interestsProperties.getTopNumber());
        } else {
            // 4.已登录，根据兴趣爱好查询
            List<Long> categoryIds = interestsService.queryMyInterestsIds();
            if (CollUtils.isEmpty(categoryIds)) {
                // 4.1.没有兴趣爱好，直接查询报名人数最多的
                courses = queryTopNByCategoryIdLv2sAndFree(
                        null, isFree, sortBy, false, interestsProperties.getTopNumber());
            } else {
                // 4.2.有爱好，查询爱好课程中报名人数最多的
                courses = queryTopNByCategoryIdLv2sAndFree(
                        categoryIds, isFree, sortBy, false, interestsProperties.getTopNumber());
            }
        }
        return courses;
    }

    /**
     * 按（二级分类集合 + 是否免费）过滤，按指定字段排序取 TopN，并把 teacher（老师id）替换为老师姓名。
     */
    private List<CourseVO> queryTopNByCategoryIdLv2sAndFree(
            List<Long> categoryIds, Boolean isFree, String sortBy, boolean isASC, int n) {
        // 1.构建过滤条件（两个条件都为空时不加 query，等价于老代码的 match_all）
        Query query = buildTopNQuery(categoryIds, isFree);
        // 2.发送请求：TopN + 排序
        SearchResponse<CourseVO> response;
        try {
            response = esClient.search(s -> {
                s.index(CourseRepository.INDEX_NAME)
                        .size(n)
                        .sort(so -> so.field(f -> f.field(sortBy)
                                .order(isASC ? SortOrder.Asc : SortOrder.Desc)));
                if (query != null) {
                    s.query(query);
                }
                return s;
            }, CourseVO.class);
        } catch (IOException e) {
            throw new CommonException(SearchErrorInfo.QUERY_COURSE_ERROR, e);
        }
        // 3.解析
        List<Hit<CourseVO>> hits = response.hits().hits();
        if (CollUtils.isEmpty(hits)) {
            return CollUtils.emptyList();
        }
        List<CourseVO> courses = new ArrayList<>(hits.size());
        Set<Long> teacherIds = new HashSet<>(hits.size());
        for (Hit<CourseVO> hit : hits) {
            // 3.1.数据转换（source 即 CourseVO；排除字段的过滤由索引文档结构决定）
            CourseVO vo = hit.source();
            if (vo == null) {
                continue;
            }
            // 3.2.获取分类id —— 此处 teacher 字段里还是"老师id 的字符串形式"
            if (StringUtils.isNotBlank(vo.getTeacher())) {
                teacherIds.add(Long.valueOf(vo.getTeacher()));
            }
            // 3.3.保存
            courses.add(vo);
        }
        teacherIds.remove(0L);
        if (teacherIds.isEmpty()) {
            return courses;
        }
        // 4.查询教师（同步 gRPC：调用失败会降级返回 null，必须判空；查不到不让整个接口失败）
        List<UserDTO> teachers = userGrpcClient.queryUserByIds(teacherIds);
        if (CollUtils.isEmpty(teachers)) {
            log.warn("教师信息为空或用户服务不可用，teacherIds={}，本次仅返回课程基础信息", teacherIds);
            return courses;
        }
        Map<String, String> tMap = teachers.stream()
                .filter(t -> t != null && t.getId() != null)
                .collect(Collectors.toMap(t -> t.getId().toString(),
                        t -> t.getName() == null ? "匿名" : t.getName(), (a, b) -> a));
        for (CourseVO c : courses) {
            c.setTeacher(tMap.getOrDefault(c.getTeacher(), "匿名"));
        }
        return courses;
    }

    /**
     * 推荐位的过滤条件：免费 + 二级分类。
     *
     * @return ES 查询对象；两个条件都为空时返回 null（调用方不加 query 条件）
     */
    private Query buildTopNQuery(List<Long> categoryIds, Boolean isFree) {
        // 注意：这里不再"两个条件都为空就返回 null" —— 必须始终带上 deleted=0 过滤，
        // 否则软删除（deleted=1）的课程会出现在推荐位里（deleted 字段由 canal 的 es7/course.yml 同步进 ES）。
        return QueryBuilders.bool(b -> {
            // 0.软删除过滤
            b.filter(QueryBuilders.term(t -> t.field("deleted").value(0)));
            // 1.1.是否免费
            if (isFree != null) {
                b.filter(QueryBuilders.term(t -> t.field(CourseRepository.FREE)
                        .value(Boolean.TRUE.equals(isFree))));
            }
            // 1.2.分类id（单个用 term，多个用 terms）
            if (categoryIds != null) {
                if (categoryIds.size() == 1) {
                    b.filter(QueryBuilders.term(t -> t.field(CourseRepository.CATEGORY_ID_LV2)
                            .value(categoryIds.getFirst().longValue())));
                } else {
                    b.filter(QueryBuilders.terms(t -> t.field(CourseRepository.CATEGORY_ID_LV2)
                            .terms(tf -> tf.value(categoryIds.stream()
                                    .map(id -> FieldValue.of(id.longValue()))
                                    .toList()))));
                }
            }
            return b;
        });
    }

    @Override
    public PageDTO<CourseVO> queryCoursesForPortal(CoursePageQuery query) {
        // 1.搜索数据
        SearchResponse<Course> response = searchForResponse(query);
        // 2.解析响应
        PageDTO<Course> result = handleSearchResponse(response, query.getPageSize());
        // 3.处理VO
        List<Course> list = result.getList();
        if (CollUtils.isEmpty(list)) {
            return PageDTO.empty(result.getTotal(), result.getPages());
        }
        // 3.1.查询教师信息（gRPC 降级返回 null/空，必须判空）
        List<Long> teacherIds = list.stream()
                .map(Course::getTeacher)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());
        List<UserDTO> teachers = userGrpcClient.queryUserByIds(teacherIds);
        Map<Long, String> teacherMap = CollUtils.isEmpty(teachers)
                ? CollUtils.emptyMap()
                : teachers.stream()
                        .filter(t -> t != null && t.getId() != null)
                        .collect(Collectors.toMap(UserDTO::getId,
                                t -> t.getName() == null ? "未知" : t.getName(), (a, b) -> a));
        if (teacherMap.isEmpty()) {
            log.warn("教师信息为空或用户服务不可用，teacherIds={}，本次老师姓名回退为「未知」", teacherIds);
        }
        // 3.2.转换VO
        List<CourseVO> vos = new ArrayList<>(list.size());
        for (Course c : list) {
            CourseVO vo = BeanUtils.copyBean(c, CourseVO.class);
            vo.setTeacher(teacherMap.getOrDefault(c.getTeacher(), "未知"));
            vos.add(vo);
        }
        return new PageDTO<>(result.getTotal(), result.getPages(), vos);
    }

    /**
     * 首页搜索框的"热门搜索"。
     *
     * <p><b>数据从哪来</b>：直接查 {@code course} 索引里销量最高的若干门课，把课程名当搜索词。
     * 不单独维护热搜词表 —— 用课程名的好处是"点了一定搜得到"，
     * 而运营维护的词表最容易出的问题就是站内根本没有对应的课。</p>
     *
     * <p><b>为什么用 {@code Course} 而不是 {@code CourseVO} 做映射类型</b>：
     * 这里只要 id / name / publishTime / sold 四个字段，用 {@code Course} 最直接。
     * 更重要的是 —— {@code CourseVO} 是**搜索接口的对外契约**，它的 {@code EXCLUDE_FIELDS}
     * 会过滤 {@code _source}；用它会让"过滤规则"和"这个接口要的字段"耦在一起，
     * 将来改搜索的字段过滤就会莫名其妙影响热搜。</p>
     *
     * <p><b>为什么 {@code name} 必须是纯文本</b>：搜索接口会把 ES 高亮标签（{@code <em>}）拼进课程名。
     * 热搜这边**没有请求高亮**，所以 {@code _source} 里的 {@code name} 本来就是原文；
     * 但为了不依赖"恰好没开高亮"这一点，这里额外做了一次标签剥离 ——
     * 这个字段最终会渲染在用户的搜索框里，宁可多一步清洗也不要显示成字面量尖括号。</p>
     */
    @Override
    public List<TrendingItemVO> queryTrendingItems() {
        return cacheHelper.getOrLoad(
                TRENDING_CACHE_KEY,
                new TypeReference<List<TrendingItemVO>>() {
                },
                TRENDING_TTL,
                TRENDING_NULL_TTL,
                this::loadTrendingItems);
    }

    private List<TrendingItemVO> loadTrendingItems() {
        int size = trendingProperties.getTopNumber();
        // size <= 0 时直接返回空：ES 的 size(0) 只回总数不回文档，返回它没有意义
        // （老项目 tj.interests.top-number 默认 0 导致推荐位永远为空的教训）
        if (size <= 0) {
            return CollUtils.emptyList();
        }

        // 1.构建查询：只取未软删除的课程，按销量倒序
        //    deleted 过滤必须始终带上，否则软删除（deleted=1）的课程会出现在热搜里
        Query query = QueryBuilders.bool(b -> b.filter(
                QueryBuilders.term(t -> t.field("deleted").value(0))));

        // 2.执行查询。只要四个字段，_source 显式收窄，避免把整个文档拉回来
        SearchResponse<Course> response;
        try {
            response = esClient.search(s -> s
                    .index(CourseRepository.INDEX_NAME)
                    .query(query)
                    .size(size)
                    .sort(so -> so.field(f -> f.field(CourseRepository.SOLD).order(SortOrder.Desc)))
                    .source(sc -> sc.filter(f -> f.includes(
                            "id",
                            CourseRepository.DEFAULT_QUERY_NAME,
                            CourseRepository.PUBLISH_TIME,
                            CourseRepository.SOLD))), Course.class);
        } catch (IOException e) {
            throw new CommonException(SearchErrorInfo.QUERY_COURSE_ERROR, e);
        }

        // 3.解析 + 打标
        List<Hit<Course>> hits = response.hits().hits();
        if (CollUtils.isEmpty(hits)) {
            return CollUtils.emptyList();
        }
        LocalDateTime newAfter = newAfter();
        List<TrendingItemVO> items = new ArrayList<>(hits.size());
        int rank = 0;
        for (Hit<Course> hit : hits) {
            Course course = hit.source();
            if (course == null) {
                continue;
            }
            String name = stripHighlightTags(course.getName());
            // 没有名字的词点了也搜不出东西，直接跳过（而不是留一条空的占位）
            if (StringUtils.isBlank(name)) {
                continue;
            }
            rank++;
            TrendingItemVO item = new TrendingItemVO();
            item.setRank(rank);
            // 雪花 id 走字符串返回，避免前端 JS 精度问题（与 CourseVO 的约定一致）
            item.setId(course.getId() == null ? null : course.getId().toString());
            item.setName(name);
            item.setHot(isHot(course.getSold()));
            item.setFresh(newAfter != null && course.getPublishTime() != null
                    && course.getPublishTime().isAfter(newAfter));
            items.add(item);
        }
        return items;
    }

    /**
     * 「新」标的时间下界；{@code newWithinDays <= 0} 表示关闭该标记，返回 {@code null}。
     */
    private LocalDateTime newAfter() {
        int days = trendingProperties.getNewWithinDays();
        return days > 0 ? LocalDateTime.now().minusDays(days) : null;
    }

    /** 是否达到「热」标阈值；销量为空视为不热 */
    private boolean isHot(Integer sold) {
        return sold != null && sold >= trendingProperties.getHotThreshold();
    }

    /**
     * 剥离 ES 高亮标签，只保留纯文本。
     *
     * <p>热搜词会被渲染进用户的搜索框并作为请求参数发回后端，
     * 带上 {@code <em>} 会让搜索词本身失配（搜不到东西）。</p>
     */
    private String stripHighlightTags(String raw) {
        if (StringUtils.isBlank(raw)) {
            return raw;
        }
        return raw.replaceAll("</?em>", "").trim();
    }

    @Override
    public List<Long> queryCoursesIdByName(String keyword) {
        // 1.构建DSL：短语匹配 name，只取 id（_source includes = id），命中数就是全部匹配
        SearchResponse<Void> response;
        try {
            response = esClient.search(s -> s
                    .index(CourseRepository.INDEX_NAME)
                    .query(q -> q.matchPhrase(m -> m
                            .field(CourseRepository.DEFAULT_QUERY_NAME)
                            .query(keyword)))
                    .source(sc -> sc.filter(f -> f.includes("id"))), Void.class);
        } catch (IOException e) {
            throw new CommonException(SearchErrorInfo.QUERY_COURSE_ERROR, e);
        }
        // 2.解析：老代码取的是 hit 的 _id（文档id），不是 _source 里的 id，这里保持一致
        List<Hit<Void>> hits = response.hits().hits();
        if (CollUtils.isEmpty(hits)) {
            return CollUtils.emptyList();
        }
        return hits.stream()
                .map(Hit::id)
                .filter(StringUtils::isNotBlank)
                .map(Long::valueOf)
                .collect(Collectors.toList());
    }

    /**
     * 用户端搜索：构建 DSL 并执行。
     */
    private SearchResponse<Course> searchForResponse(CoursePageQuery query) {
        try {
            return esClient.search(s -> {
                // 2.1.构建query + 索引
                s.index(CourseRepository.INDEX_NAME).query(buildBasicQuery(query));
                // 2.2.排序
                String sortBy = query.getSortBy();
                if (StringUtils.isNotBlank(sortBy)) {
                    s.sort(so -> so.field(f -> f.field(sortBy)
                            .order(Boolean.TRUE.equals(query.getIsAsc()) ? SortOrder.Asc : SortOrder.Desc)));
                }
                // 2.3.分页
                s.from(query.from()).size(query.getPageSize());
                // 2.4.高亮（只高亮课程名，与老代码一致）
                s.highlight(h -> h.fields(CourseRepository.DEFAULT_QUERY_NAME, f -> f));
                // 2.5.排除前端不需要的字段
                s.source(sc -> sc.filter(f -> f.excludes(List.of(CourseVO.EXCLUDE_FIELDS))));
                return s;
            }, Course.class);
        } catch (IOException e) {
            throw new CommonException(ErrorInfo.Msg.SERVER_INTER_ERROR, e);
        }
    }

    /**
     * 构建用户端搜索的 bool 查询：关键字（match_phrase / match_all）+ 分类/免费/类型/更新时间范围过滤。
     */
    private Query buildBasicQuery(CoursePageQuery query) {
        return QueryBuilders.bool(b -> {
            // 0.soft-delete filter: rows with deleted=1 must not appear in search results (synced from MySQL by canal).
            b.filter(QueryBuilders.term(tt -> tt.field("deleted").value(0)));
            // 2.关键字搜索
            String keyword = query.getKeyword();
            if (StringUtils.isBlank(keyword)) {
                b.must(QueryBuilders.matchAll(m -> m));
            } else {
                b.must(QueryBuilders.matchPhrase(m -> m
                        .field(CourseRepository.DEFAULT_QUERY_NAME)
                        .query(keyword)));
            }
            // 3.其它条件
            if (query.getCategoryIdLv1() != null) {
                b.filter(QueryBuilders.term(t -> t.field(CourseRepository.CATEGORY_ID_LV1)
                        .value(query.getCategoryIdLv1().longValue())));
            }
            if (query.getCategoryIdLv2() != null) {
                b.filter(QueryBuilders.term(t -> t.field(CourseRepository.CATEGORY_ID_LV2)
                        .value(query.getCategoryIdLv2().longValue())));
            }
            if (query.getCategoryIdLv3() != null) {
                b.filter(QueryBuilders.term(t -> t.field(CourseRepository.CATEGORY_ID_LV3)
                        .value(query.getCategoryIdLv3().longValue())));
            }
            if (query.getFree() != null) {
                b.filter(QueryBuilders.term(t -> t.field(CourseRepository.FREE)
                        .value(Boolean.TRUE.equals(query.getFree()))));
            }
            if (query.getType() != null) {
                b.filter(QueryBuilders.term(t -> t.field(CourseRepository.TYPE)
                        .value(query.getType().longValue())));
            }
            // 4.更新时间区间（老代码用的是 updateTime 字段）
            LocalDateTime beginTime = query.getBeginTime();
            LocalDateTime endTime = query.getEndTime();
            if (beginTime != null || endTime != null) {
                b.filter(QueryBuilders.range(r -> {
                    r.field(CourseRepository.UPDATE_TIME);
                    if (beginTime != null) {
                        r.gte(JsonData.of(beginTime));
                    }
                    if (endTime != null) {
                        r.lte(JsonData.of(endTime));
                    }
                    return r;
                }));
            }
            return b;
        });
    }

    /**
     * 解析搜索响应：总条数、总页数、文档列表，并把高亮片段覆盖回课程名。
     *
     * @param pageSize 每页大小（用于算总页数，与老代码一致）
     */
    private PageDTO<Course> handleSearchResponse(SearchResponse<Course> response, int pageSize) {
        HitsMetadata<Course> searchHits = response.hits();
        // 1.总条数
        long total = searchHits.total() == null ? 0L : searchHits.total().value();
        // 2.总页数
        long totalPages = pageSize <= 0 ? 0L : (total + pageSize - 1) / pageSize;
        // 3.获取命中的数据
        List<Hit<Course>> hits = searchHits.hits();
        if (CollUtils.isEmpty(hits)) {
            return new PageDTO<>(total, totalPages, CollUtils.emptyList());
        }
        // 4.遍历
        List<Course> list = new ArrayList<>(hits.size());
        for (Hit<Course> hit : hits) {
            // 5.获取某一条source
            Course course = hit.source();
            if (course == null) {
                continue;
            }
            // 6.处理高亮：老代码把 fragments 用 StringUtils.join 拼起来覆盖 name
            Map<String, List<String>> highlightFields = hit.highlight();
            if (CollUtils.isNotEmpty(highlightFields)) {
                List<String> fragments = highlightFields.get(CourseRepository.DEFAULT_QUERY_NAME);
                if (CollUtils.isNotEmpty(fragments)) {
                    course.setName(String.join("", fragments));
                }
            }
            list.add(course);
        }
        return new PageDTO<>(total, totalPages, list);
    }
}
