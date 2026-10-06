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
 * Elasticsearch 客户端装配（ES 官方 Java API 客户端 8.11.4）。
 *
 * <p><b>为什么这里要手写 Bean，而不是注入现成的 {@code ElasticsearchClient}</b>：
 * Spring Boot 4 把 ES 自动配置挪到了独立模块 {@code spring-boot-elasticsearch}，
 * 而本模块的依赖里只有 {@code co.elastic.clients:elasticsearch-java}（见 {@code tj-search/pom.xml}），
 * <b>没有</b> {@code spring-boot-starter-elasticsearch}，因此容器里不会有自动配置的
 * {@code RestClient}/{@code ElasticsearchClient}——直接注入会在启动时
 * {@code NoSuchBeanDefinitionException}。这里显式装配这几层，行为与自动配置等价：
 * {@code spring.elasticsearch.uris} → {@code RestClient} → {@code RestClientTransport} → {@code ElasticsearchClient}。
 * （若后续把 starter 加进来，删掉本类即可，两者不会同时生效 —— Boot 的自动配置带
 * {@code @ConditionalOnMissingBean}，用户配置优先。）</p>
 *
 * <p><b>为什么 {@link JsonpMapper} 要自定义 ObjectMapper</b>：{@code JacksonJsonpMapper} 的无参构造
 * 只创建一个裸 {@code ObjectMapper}，<b>不注册</b> {@code JavaTimeModule}；而索引文档
 * {@code Course.publishTime} 是 {@code LocalDateTime}，裸 mapper 序列化时会直接抛
 * {@code InvalidDefinitionException}。注册 {@code JavaTimeModule} 并关掉
 * {@code WRITE_DATES_AS_TIMESTAMPS} 后写成 ISO-8601 字符串（{@code 2022-07-18T19:52:36}），
 * 与老项目 Spring Data Elasticsearch 的默认写法一致，也能被 ES 的 {@code date} 动态映射识别
 * （Canal 同步那条链路写入的也是同样格式）。</p>
 *
 * <p><b>为什么 {@code JacksonJsonpMapper} 需要补 Jackson 2 依赖</b>：ES 官方客户端 8.x 的
 * {@code JacksonJsonpMapper} 是基于 Jackson 2（{@code com.fasterxml.jackson.databind}）实现的，
 * 但 {@code elasticsearch-java} 的 pom 并没有把它作为依赖带进来。所以 pom 里显式补了
 * {@code jackson-databind} 与 {@code jackson-datatype-jsr310}（版本由 Boot 的 jackson-2-bom 管理）。</p>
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
