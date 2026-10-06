package com.tjxt.tjsearch.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Elasticsearch 连接配置（前缀与 Spring Boot 官方一致：{@code spring.elasticsearch}）。
 *
 * <p>对应 {@code docker/nacos/search-service.yaml} 的
 * {@code spring.elasticsearch.uris: ${TJ_ELASTICSEARCH_URIS:http://127.0.0.1:9200}}。</p>
 *
 * <p><b>为什么要自己写这个类</b>：Spring Boot 4 把 ES 的自动配置从
 * {@code spring-boot-autoconfigure} 拆到了独立模块 {@code spring-boot-elasticsearch}
 * （由 {@code spring-boot-starter-elasticsearch} / {@code spring-boot-starter-data-elasticsearch} 引入）。
 * 本模块只声明了官方客户端 {@code co.elastic.clients:elasticsearch-java}，<b>拿不到那份自动配置</b>，
 * 也就没有现成的 {@code ElasticsearchProperties} Bean 可注入，所以这里自定义一份。</p>
 *
 * <p>用 {@code List<String>} 而不是 {@code String}：既支持 yaml 里写成列表，
 * 也支持 {@code uris: http://a:9200,http://b:9200} 这种逗号分隔的写法（Spring 的宽松绑定会自动拆分）。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "spring.elasticsearch")
public class ElasticsearchProperties {

    /** ES 节点地址，可配置多个（逗号分隔或 yaml 列表） */
    private List<String> uris = List.of("http://127.0.0.1:9200");
}
