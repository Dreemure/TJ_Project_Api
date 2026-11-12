package com.tjxt.tjsearch.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Elasticsearch 连接配置，绑定 spring.elasticsearch。
 */
@Data
@Component
@ConfigurationProperties(prefix = "spring.elasticsearch")
public class ElasticsearchProperties {

    /** ES 节点地址，可配置多个（逗号分隔或 yaml 列表） */
    private List<String> uris = List.of("http://127.0.0.1:9200");
}
