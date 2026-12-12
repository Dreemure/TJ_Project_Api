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
 * 使用 Elasticsearch 8 客户端维护课程索引及销量。
 * <p>索引 mapping 由初始化脚本创建，销量通过内联 Painless 更新。
 */
@Slf4j
@Component
public class CourseRepositoryImpl implements CourseRepository {

    /** ES 客户端（Bean 由 {@code Config/ElasticsearchConfig} 装配） */
    private final ElasticsearchClient esClient;

    /**
     * 初始化课程所需的依赖与配置。
     *
     * @param esClient 用于访问elasticsearch的依赖
     */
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
                    .script(s -> s
                            .source(incrementSource(field))
                            .params(INCREMENT_SOLD_SCRIPT_PARAM, JsonData.of(amount))), Void.class);
        } catch (Exception e) {
            throw new CommonException(UPDATE_COURSE_STATUS_ERROR, e);
        }
    }

    @Override
    public void incrementSold(List<Long> courseIds, int amount) {
        // 1.组装 bulk 请求：每个课程一条"脚本更新"操作
        List<BulkOperation> operations = new ArrayList<>(courseIds.size());
        for (Long courseId : courseIds) {
            BulkOperation operation = BulkOperation.of(o -> o.update(u -> u
                    .index(INDEX_NAME)
                    .id(courseId.toString())
                    .action(a -> a.script(s -> s
                            .source(incrementSource(SOLD))
                            .params(INCREMENT_SOLD_SCRIPT_PARAM, JsonData.of(amount))))));
            operations.add(operation);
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
