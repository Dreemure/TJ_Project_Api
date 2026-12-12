package com.tjxt.payservice.webprobe;

import com.tjxt.payservice.Config.PaySecurityConfig;
import com.tjxt.payservice.Controller.PayChannelController;
import com.tjxt.payservice.Service.IPayChannelService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

/**
 * 回归用例：{@link PaySecurityConfig} 生效后，pay-service 的接口是否真的放行。
 *
 * <p>与 {@link PayServiceDefaultSecurityChainTest} 用同一个探针上下文，唯一区别是
 * 额外导入了 {@code PaySecurityConfig}。断言分两层：</p>
 * <ul>
 *   <li>真实控制器接口 {@code GET /v2/pay-channels/list} 返回 200 且进到了 controller
 *       （body 是 handler 的返回值，不是 401 的认证错误）；</li>
 *   <li>未映射的路径由 MVC 返回 4xx（这里是被 PUT-only 的 {@code /{id}} 匹配出的 405），
 *       而不是被安全链拦成 401，说明安全链对"所有请求"都放行、不是只放行白名单路径。</li>
 * </ul>
 */
@SpringBootTest(
        classes = PayWebProbeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.config.name=paywebprobe",
                // 同 PayServiceDefaultSecurityChainTest：不加载真实 Nacos 配置，仅满足 config.import 校验
                "spring.config.import=optional:nacos:paywebprobe.yaml",
                "spring.cloud.nacos.config.server-addr=127.0.0.1:18848"
        })
@Import({PayChannelController.class, PaySecurityConfig.class})
class PaySecurityConfigTest {

    @LocalServerPort
    private int port;

    @MockitoBean
    private IPayChannelService channelService;

    private final RestTemplate rest = new RestTemplate();

    // 把 4xx/5xx 当普通响应返回，便于直接断言状态码
    // （Spring 7 的 ResponseErrorHandler 只剩 hasError 一个抽象方法，可直接用 lambda）
    {
        rest.setErrorHandler(response -> false);
    }

    @Test
    void payChannelReadApiIsPermittedWithoutAuthentication() {
        given(channelService.list()).willReturn(List.of());

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        ResponseEntity<String> response = rest.exchange(
                url("/v2/pay-channels/list"),
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class);

        assertThat(response.getStatusCode().value())
                .as("放行后匿名 GET 应返回 200 并能看到 controller 的返回值")
                .isEqualTo(200);
        assertThat(response.getBody())
                .as("body 应为 controller 返回的空渠道列表")
                .isEqualTo("[]");
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE))
                .as("放行后不应再出现认证挑战头")
                .isNull();
        System.out.println("[probe-permit-all] GET /v2/pay-channels/list -> "
                + response.getStatusCode().value() + ", body=" + response.getBody());
    }

    @Test
    void unknownPathIsNotBlockedBySecurityChain() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        ResponseEntity<String> response = rest.exchange(
                url("/v2/pay-channels/not-mapped"),
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class);

        assertThat(response.getStatusCode().value())
                .as("放行后请求应抵达 MVC（405 来自 PUT-only 的 /{id} 映射），而不是被安全链拦成 401")
                .isEqualTo(405);
        System.out.println("[probe-permit-all] GET /v2/pay-channels/not-mapped -> "
                + response.getStatusCode().value());
    }

    private String url(String path) {
        return "http://localhost:" + port + path;
    }
}
