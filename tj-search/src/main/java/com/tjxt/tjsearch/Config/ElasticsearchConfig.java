package com.tjxt.tjsearch.Config;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.JsonpMapper;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * 显式创建 Elasticsearch 8 客户端，按配置设置地址及可选认证。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class ElasticsearchConfig {

    private final ElasticsearchProperties properties;

    /**
     * ES 低层 REST 客户端（连接池 + 节点发现）。
     *
     * <p>构造 {@code RestClient} 不会立刻建立连接，所以即使 ES 未启动也不影响应用启动；
     * 真正报错会发生在第一次查询时。{@code destroyMethod = "close"} 保证应用关闭时释放连接池。</p>
     */
    @Bean(destroyMethod = "close")
    public RestClient elasticsearchRestClient() {
        HttpHost[] hosts = properties.getUris().stream()
                .filter(StringUtils::hasText)
                .map(HttpHost::create)
                .toArray(HttpHost[]::new);
        if (hosts.length == 0) {
            // 配置成空列表时给出可读的兜底，避免 RestClient.builder() 抛出的"参数为空"难以定位
            hosts = new HttpHost[]{HttpHost.create("http://127.0.0.1:9200")};
        }
        log.info("初始化 Elasticsearch 客户端，节点：{}", (Object) hosts);
        return RestClient.builder(hosts).build();
    }

    /**
     * JSON 映射器：负责 POJO ↔ ES JSON 的序列化（关键点是 Java 8 时间类型，见类注释）。
     */
    @Bean
    public JsonpMapper jsonpMapper() {
        ObjectMapper objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return new JacksonJsonpMapper(objectMapper);
    }

    /** 传输层：把低层 REST 客户端与 JSON 映射器组合起来 */
    @Bean(destroyMethod = "close")
    public ElasticsearchTransport elasticsearchTransport(RestClient restClient, JsonpMapper jsonpMapper) {
        return new RestClientTransport(restClient, jsonpMapper);
    }

    /** 业务侧真正使用的客户端（所有索引读写都走它） */
    @Bean
    public ElasticsearchClient elasticsearchClient(ElasticsearchTransport transport) {
        return new ElasticsearchClient(transport);
    }
}
