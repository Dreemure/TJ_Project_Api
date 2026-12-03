package com.tjxt.tjsearch.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Elasticsearch 连接配置，绑定 spring.elasticsearch。
 *
 * <p>这里只声明本服务**实际用到**的键。注意 {@code ssl.bundle} 是给自定义 RestClient 用的
 * （见 {@link ElasticsearchConfig}）——Spring Boot 自带的 ES 自动配置在存在自定义 RestClient 时不会生效。
 */
@Data
@Component
@ConfigurationProperties(prefix = "spring.elasticsearch")
public class ElasticsearchProperties {

    /** ES 节点地址，可配置多个（逗号分隔或 yaml 列表）。 */
    private List<String> uris = List.of("http://127.0.0.1:9200");

    /** 基本认证用户名（ES 开启 xpack.security 时需要）。 */
    private String username;

    /** 基本认证密码。生产环境由环境变量/密钥注入，不要写进配置文件。 */
    private String password;

    /** TLS 配置。 */
    private Ssl ssl = new Ssl();

    /**
     * 承载SSL处理过程中的数据与约定。
     */
    @Data
    public static class Ssl {

        /** 内部 CA 的 SslBundle 名字；为空表示不启用 TLS（明文 ES）。 */
        private String bundle;
    }
}
