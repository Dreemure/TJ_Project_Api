package com.tjxt.tjsearch.Repository.Impl;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.GetResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.json.JsonData;
import com.tjxt.tjcommon.Exceptions.CommonException;
import com.tjxt.tjsearch.Entity.Course;
import com.tjxt.tjsearch.Repository.CourseRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.tjxt.tjsearch.Constants.SearchErrorInfo.*;

/**
 * 课程索引读写实现（ES 官方 Java API 客户端）。
 *
 * <p><b>与老实现的对应关系</b>：老项目用 ES 7 的 {@code RestHighLevelClient}
 * （{@code IndexRequest}/{@code GetRequest}/{@code UpdateRequest}/{@code BulkRequest} + {@code XContentType.JSON}），
 * 新项目只有 ES 8 官方客户端 {@code co.elastic.clients:elasticsearch-java}，因此逐个方法改写为
 * 等价的强类型 DSL，<b>索引名、文档 id、脚本语义、批量行为、异常文案全部保持原样</b>：</p>
 * <ul>
 *     <li>{@code index(...)} ↔ 老 {@code save}</li>
 *     <li>{@code delete(...)} ↔ 老 {@code deleteById}</li>
 *     <li>{@code get(..., Course.class)} ↔ 老 {@code findById}（老代码手写 JSON 反序列化，
 *         这里交给 {@code JacksonJsonpMapper}，并用 {@code found()} 判空，避免老代码
 *         {@code response.getSourceAsString()} 为 null 时静默返回 empty 之外的歧义）</li>
 *     <li>{@code update(...).doc(map)} ↔ 老 {@code updateById}（老代码把 {@code Object...} 直接丢给
 *         {@code UpdateRequest.doc}，这里显式支持"成对的字段-值"或"一个 Map"两种传法）</li>
 *     <li>内联 painless 脚本 ↔ 老 {@code increment}；{@code incrementSold} 老代码用的是存储脚本
 *         {@code increment_sold}，仓库里没有任何地方注册它，这里改为<b>源码完全一致的内联脚本</b>
 *         （原因见 {@code CourseRepository#INCREMENT_SOLD_SCRIPT_ID}）</li>
 * </ul>
 *
 * <p><b>为什么不需要索引结构初始化</b>：{@code course} 索引的 mapping/settings 由 Canal 侧
 * （{@code docker/canal-adapter/es7/course.yml}）与老项目落库的数据共同决定，老实现同样没有创建索引的代码，
 * 因此这里保持"只读写、不建索引"。</p>
 */
@Slf4j
@Component
public class CourseRepositoryImpl implements CourseRepository {

    /** ES 客户端（Bean 由 {@code Config/ElasticsearchConfig} 装配） */
    private final ElasticsearchClient esClient;

    public CourseRepositoryImpl(ElasticsearchClient esClient) {
        this.esClient = esClient;
    }

    @Override
    public void save(Course course) {
        try {
            esClient.index(i -> i
                    .index(INDEX_NAME)
                    .id(course.getId().toString())
                    .document(course));
        } catch (Exception e) {
            throw new CommonException(SAVE_COURSE_ERROR, e);
        }
    }

    @Override
    public void deleteById(Long courseId) {
        try {
            esClient.delete(d -> d
                    .index(INDEX_NAME)
                    .id(courseId.toString()));
        } catch (Exception e) {
            throw new CommonException(SAVE_COURSE_ERROR, e);
        }
    }

    @Override
    public Optional<Course> findById(Long courseId) {
        GetResponse<Course> response;
        try {
            response = esClient.get(g -> g
                    .index(INDEX_NAME)
                    .id(courseId.toString()), Course.class);
        } catch (IOException e) {
            throw new CommonException(QUERY_COURSE_ERROR, e);
        }
        // 文档不存在时 found() 为 false，source() 为 null —— 两者都要判，等价于老代码的 isBlank(source)
        if (!response.found() || response.source() == null) {
            return Optional.empty();
        }
        return Optional.of(response.source());
    }

    @Override
    public void updateById(Long courseId, Object... docs) {
        Map<String, Object> doc = toDocMap(docs);
        try {
            esClient.update(u -> u
                    .index(INDEX_NAME)
                    .id(courseId.toString())
                    .doc(doc), Void.class);
        } catch (Exception e) {
            throw new CommonException(UPDATE_COURSE_STATUS_ERROR, e);
        }
    }

    @Override
    public void increment(Long courseId, String field, int amount) {
        try {
            esClient.update(u -> u
                    .index(INDEX_NAME)
                    .id(courseId.toString())
                    .script(s -> s.inline(i -> i
                            .source(incrementSource(field))
                            .params(INCREMENT_SOLD_SCRIPT_PARAM, JsonData.of(amount)))), Void.class);
        } catch (Exception e) {
            throw new CommonException(UPDATE_COURSE_STATUS_ERROR, e);
        }
    }

    @Override
    public void incrementSold(List<Long> courseIds, int amount) {
        // 1.组装 bulk 请求：每个课程一条"脚本更新"操作
        List<BulkOperation> operations = new ArrayList<>(courseIds.size());
        for (Long courseId : courseIds) {
            operations.add(BulkOperation.of(o -> o.update(u -> u
                    .index(INDEX_NAME)
                    .id(courseId.toString())
                    .action(a -> a.script(s -> s.inline(i -> i
                            .source(incrementSource(SOLD))
                            .params(INCREMENT_SOLD_SCRIPT_PARAM, JsonData.of(amount))))))));
        }
        // 2.发送请求
        try {
            BulkResponse bulkResponse = esClient.bulk(b -> b.operations(operations));
            logBulkFailures(bulkResponse);
        } catch (Exception e) {
            throw new CommonException(UPDATE_COURSE_STATUS_ERROR, e);
        }
    }

    @Override
    public void saveAll(List<Course> list) {
        // 1.组装 bulk 请求
        List<BulkOperation> operations = new ArrayList<>(list.size());
        for (Course course : list) {
            operations.add(BulkOperation.of(o -> o.index(i -> i
                    .index(INDEX_NAME)
                    .id(course.getId().toString())
                    .document(course))));
        }
        // 2.批处理
        try {
            BulkResponse bulkResponse = esClient.bulk(b -> b.operations(operations));
            logBulkFailures(bulkResponse);
        } catch (IOException e) {
            throw new CommonException(SAVE_COURSE_ERROR, e);
        }
    }

    @Override
    public void deleteByIds(List<Long> courseIds) {
        // 1.组装 bulk 请求
        List<BulkOperation> operations = new ArrayList<>(courseIds.size());
        for (Long courseId : courseIds) {
            operations.add(BulkOperation.of(o -> o.delete(d -> d
                    .index(INDEX_NAME)
                    .id(courseId.toString()))));
        }
        // 2.批处理
        try {
            BulkResponse bulkResponse = esClient.bulk(b -> b.operations(operations));
            logBulkFailures(bulkResponse);
        } catch (IOException e) {
            throw new CommonException(SAVE_COURSE_ERROR, e);
        }
    }

    /* ==================== 内部工具 ==================== */

    /**
     * 生成自增脚本源码：{@code ctx._source.<field> += params.count}。
     * <p>字段名来自常量（{@code sold} 等），不接受外部任意输入拼接的场景下没有注入风险。</p>
     */
    private String incrementSource(String field) {
        return "ctx._source." + field + " += params." + INCREMENT_SOLD_SCRIPT_PARAM;
    }

    /**
     * 把 {@code updateById} 的可变参数规整成"字段 → 值"的 Map。
     *
     * <p>兼容老代码 {@code UpdateRequest.doc(Object...)} 的两种传法：
     * 单个 {@code Map}，或成对的 {@code "field", value}。</p>
     */
    private Map<String, Object> toDocMap(Object... docs) {
        Map<String, Object> doc = new LinkedHashMap<>();
        if (docs == null || docs.length == 0) {
            return doc;
        }
        if (docs.length == 1 && docs[0] instanceof Map<?, ?> map) {
            map.forEach((k, v) -> doc.put(String.valueOf(k), v));
            return doc;
        }
        if (docs.length % 2 != 0) {
            throw new CommonException(UPDATE_COURSE_STATUS_ERROR,
                    new IllegalArgumentException("局部更新必须传「字段, 值」成对的参数"));
        }
        for (int i = 0; i < docs.length; i += 2) {
            doc.put(String.valueOf(docs[i]), docs[i + 1]);
        }
        return doc;
    }

    /**
     * 批量结果检查：单个文档失败（HTTP 状态 >= 400，等价于老代码的 {@code RestStatus.BAD_REQUEST}）时只记日志。
     * <p>与老代码一致 —— 批量写索引属于"尽力而为"，个别文档失败不应让整批调用抛异常。</p>
     */
    private void logBulkFailures(BulkResponse bulkResponse) {
        if (bulkResponse == null || !bulkResponse.errors()) {
            return;
        }
        for (BulkResponseItem item : bulkResponse.items()) {
            if (item.status() >= 400) {
                log.error("批处理失败，id:{}, 原因:{}", item.id(),
                        item.error() == null ? item.status() : item.error().reason());
            }
        }
    }
}
