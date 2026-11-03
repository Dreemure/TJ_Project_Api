package com.tjxt.tjgateway.Config;

import io.netty.handler.ssl.SslContext;
import io.netty.handler.ssl.SslContextBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.gateway.config.HttpClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.io.InputStream;

/**
 * 让 Spring Cloud Gateway 的 Reactor Netty 上游请求信任内部 CA，并携带网关客户端证书。
 */
@Configuration
@ConditionalOnProperty(name = "gw.upstream-tls.enabled", havingValue = "true")
public class UpstreamTlsConfig {

    @Bean
    public HttpClientCustomizer upstreamMtlsCustomizer(
            UpstreamTlsProperties properties,
            ResourceLoader resourceLoader) throws IOException, SSLException {
        SslContext sslContext = buildContext(properties, resourceLoader);
        return httpClient -> httpClient.secure(spec -> spec.sslContext(sslContext));
    }

    private SslContext buildContext(
            UpstreamTlsProperties properties,
            ResourceLoader resourceLoader) throws IOException, SSLException {
        Resource ca = required(resourceLoader, properties.getCa(), "gw.upstream-tls.ca");
        Resource certificate = required(
                resourceLoader, properties.getClientCertificate(), "gw.upstream-tls.client-certificate");
        Resource key = required(
                resourceLoader, properties.getClientKey(), "gw.upstream-tls.client-key");
        try (InputStream caInput = ca.getInputStream();
             InputStream certificateInput = certificate.getInputStream();
             InputStream keyInput = key.getInputStream()) {
            return SslContextBuilder.forClient()
                    .trustManager(caInput)
                    .keyManager(certificateInput, keyInput)
                    .build();
        }
    }

    private Resource required(ResourceLoader loader, String location, String property) {
        if (location == null || location.isBlank()) {
            throw new IllegalStateException(property + " 未配置");
        }
        Resource resource = loader.getResource(location);
        if (!resource.exists()) {
            throw new IllegalStateException(property + " 指向的文件不存在：" + location);
        }
        return resource;
    }
}
