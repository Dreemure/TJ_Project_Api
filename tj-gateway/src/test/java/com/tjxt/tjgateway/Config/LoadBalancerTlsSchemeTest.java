package com.tjxt.tjgateway.Config;

import com.alibaba.cloud.nacos.NacosServiceInstance;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancerUriTools;

import java.net.URI;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 「内部链路加密后，网关的 lb:// 会不会自动改走 https」——这条链路的可执行版断言。
 *
 * <p>它不是理论问题：网关路由写的是 {@code lb://服务名}，协议最终由**服务实例的 secure 标记**决定。
 * 一旦这个标记没传过来，网关就会拿明文 http 去连已经开了 TLS 的服务端口，
 * 报的是 SSLHandshakeException，看起来像证书配错，实际是协议选错。
 *
 * <h2>三段链路各由谁负责</h2>
 * <ol>
 *   <li>{@code spring.cloud.nacos.discovery.secure=true} → 注册元数据 {@code secure=true}：
 *       由 nacos-discovery 的 {@code NacosDiscoveryProperties.init()}（{@code @PostConstruct}）注入；</li>
 *   <li>元数据回到发现方 → {@code NacosServiceInstance.secure=true}：
 *       见 {@code NacosServiceDiscovery}（按 metadata 里的 {@code secure} 设置实例标记）；</li>
 *   <li>{@code secure=true} → 目标 URI 用 https：由下面的测试直接断言，
 *       用的是网关 {@code ReactiveLoadBalancerClientFilter} 内部同一个工具类。</li>
 * </ol>
 *
 * <p>第 1、2 段是第三方库的行为，靠源码与真实 Nacos 环境核对；第 3 段是本仓库依赖的前提，因此在这里锁住。
 */
class LoadBalancerTlsSchemeTest {

    @Test
    void nacosInstanceDerivesSchemeFromSecureFlag() {
        NacosServiceInstance secure = nacosInstance(true);
        NacosServiceInstance insecure = nacosInstance(false);

        // NacosServiceInstance 重写了 getScheme()：返回 getUri().getScheme()，
        // 而 ServiceInstance.createUri 是按 isSecure() 选协议的
        assertThat(secure.getScheme()).isEqualTo("https");
        assertThat(insecure.getScheme()).isEqualTo("http");
        assertThat(ServiceInstance.createUri(secure).toString()).isEqualTo("https://127.0.0.1:18443");
        assertThat(ServiceInstance.createUri(insecure).toString()).isEqualTo("http://127.0.0.1:18443");
    }

    @Test
    void gatewaySelectsHttpsForSecureInstances() {
        URI original = URI.create("lb://fake-service/ping");

        // 网关的 ReactiveLoadBalancerClientFilter 内部就是调这个方法重建目标 URI
        assertThat(LoadBalancerUriTools.reconstructURI(nacosInstance(true), original).toString())
                .isEqualTo("https://127.0.0.1:18443/ping");
        assertThat(LoadBalancerUriTools.reconstructURI(nacosInstance(false), original).toString())
                .isEqualTo("http://127.0.0.1:18443/ping");
    }

    private static NacosServiceInstance nacosInstance(boolean secure) {
        NacosServiceInstance instance = new NacosServiceInstance();
        instance.setServiceId("fake-service");
        instance.setHost("127.0.0.1");
        instance.setPort(18443);
        instance.setSecure(secure);
        instance.setMetadata(secure ? Map.of("secure", "true") : Map.of());
        return instance;
    }
}
