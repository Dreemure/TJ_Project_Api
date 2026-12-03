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
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.elasticsearch.client.RestClient;
import org.elasticsearch.client.RestClientBuilder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * 显式创建 Elasticsearch 8 客户端，按配置设置地址、TLS 与可选认证。
 *
 * <p>为什么 TLS 要在这里手工接：这个客户端是**自己 new 的 RestClient**，
 * 不走 Spring Boot 的自动配置，所以 {@code spring.elasticsearch.ssl.bundle} 对它**不生效** ——
 * 配了 bundle 仍然会用 JVM 默认信任库，报 {@code PKIX path building failed}。
 * 这里显式从 {@link SslBundles} 取 bundle 并设置到 Apache HttpClient 上。
 *
 * <p>配置项：
 * <pre>
 * spring:
 *   elasticsearch:
 *     uris: https://127.0.0.1:9200
 *     username: ${TJ_ELASTICSEARCH_USERNAME:}
 *     password: ${TJ_ELASTICSEARCH_PASSWORD:}
 *     ssl:
 *       bundle: internal      # 可选：自己配置 SSL Bundle 名字
 * </pre>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class ElasticsearchConfig {

    private final ElasticsearchProperties properties;
    private final ObjectProvider<SslBundles> sslBundlesProvider;

    /**
     * ES 低层 REST 客户端（连接池 + 节点发现）。
     *
     * <p>构造 {@code RestClient} 不会立刻建立连接，所以即使 ES 未启动也不影响应用启动；
     * 真正报错会发生在第一次查询时。{@code destroyMethod = "close"} 保证应用关闭时释放连接池。</p>
     * @return rest客户端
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

        RestClientBuilder builder = RestClient.builder(hosts);
        boolean httpsRequired = java.util.Arrays.stream(hosts)
                .anyMatch(host -> "https".equalsIgnoreCase(host.getSchemeName()));
        SslBundle bundle = resolveSslBundle(httpsRequired);
        BasicCredentialsProvider credentials = basicCredentials();

        if (bundle != null || credentials != null) {
            // 只能设置一次回调：先 TLS 再认证，两者共用同一个 HttpClient 配置
            builder.setHttpClientConfigCallback(httpClient -> {
                if (credentials != null) {
                    httpClient.setDefaultCredentialsProvider(credentials);
                }
                if (bundle != null) {
                    httpClient.setSSLContext(bundle.createSslContext());
                }
                return httpClient;
            });
        }

        log.info("初始化 Elasticsearch 客户端，节点：{}，TLS={}，认证={}",
                (Object) hosts,
                bundle == null ? "关闭" : "开启（bundle=" + properties.getSsl().getBundle() + "）",
                credentials == null ? "关闭" : "开启（用户=" + properties.getUsername() + "）");
        return builder.build();
    }

    /**
     * 取内部 CA 的 bundle。
     *
     * <p>只在**至少一个节点是 https** 时才取：明文 ES 上加 SSLContext 没有意义，
     * 还会让人误以为"已经加密了"。
     * 配了 bundle 却取不到则**启动失败**——静默降级成明文是最不该发生的事。
     */
    private SslBundle resolveSslBundle(boolean httpsRequired) {
        if (!httpsRequired) {
            return null;
        }
        String bundleName = properties.getSsl() == null ? null : properties.getSsl().getBundle();
        if (!StringUtils.hasText(bundleName)) {
            throw new IllegalStateException("ES 节点使用 https，但没有配置 spring.elasticsearch.ssl.bundle："
                    + "无法校验服务端证书。请显式配置 bundle，或改回 http");
        }
        SslBundles sslBundles = sslBundlesProvider.getIfAvailable();
        if (sslBundles == null) {
            throw new IllegalStateException("配置了 spring.elasticsearch.ssl.bundle=" + bundleName
                    + "，但容器里没有 SslBundles（检查 spring.ssl.bundle.pem.* 是否定义）");
        }
        return sslBundles.getBundle(bundleName);
    }

    /** 可选的基本认证：ES 开了 xpack.security 时需要。 */
    private BasicCredentialsProvider basicCredentials() {
        if (!StringUtils.hasText(properties.getUsername())) {
            return null;
        }
        BasicCredentialsProvider provider = new BasicCredentialsProvider();
        provider.setCredentials(AuthScope.ANY,
                new UsernamePasswordCredentials(properties.getUsername(), properties.getPassword()));
        return provider;
    }

    /**
     * JSON 映射器：负责 POJO ↔ ES JSON 的序列化（关键点是 Java 8 时间类型，见类注释）。
     * @return jsonpmapper
     */
    @Bean
    public JsonpMapper jsonpMapper() {
        ObjectMapper objectMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return new JacksonJsonpMapper(objectMapper);
    }

    /**
     * 传输层：把低层 REST 客户端与 JSON 映射器组合起来
     *
     * @param restClient 用于访问rest的依赖
     * @param jsonpMapper 用于访问jsonpmapper的依赖
     * @return elasticsearchtransport
     */
    @Bean(destroyMethod = "close")
    public ElasticsearchTransport elasticsearchTransport(RestClient restClient, JsonpMapper jsonpMapper) {
        return new RestClientTransport(restClient, jsonpMapper);
    }

    /**
     * 业务侧真正使用的客户端（所有索引读写都走它）
     *
     * @param transport 负责发送 HTTP 请求的 Elasticsearch 客户端传输层
     * @return elasticsearch客户端
     */
    @Bean
    public ElasticsearchClient elasticsearchClient(ElasticsearchTransport transport) {
        return new ElasticsearchClient(transport);
    }
}
