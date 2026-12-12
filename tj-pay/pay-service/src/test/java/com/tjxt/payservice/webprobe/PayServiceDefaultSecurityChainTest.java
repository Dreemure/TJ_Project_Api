package com.tjxt.payservice.webprobe;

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
 * 定性用例：什么都不配时，Spring Boot 4 的默认安全链到底拦不拦？
 *
 * <p>用真实的 Servlet 容器 + 真实 HTTP 请求（不是 MockMvc），模拟 curl 访问
 * {@code GET /v2/pay-channels/list}，断言默认链在两类请求上的真实行为：
 * API 请求（{@code Accept: application/json}）→ 401 + {@code WWW-Authenticate: Basic}；
 * 浏览器请求（{@code Accept: text/html}）→ 302 到 {@code /login}（formLogin 的入口点）。
 * 这同时回答了"默认链拦不拦、返回 401 还是 302"。</p>
 *
 * <p>该用例<b>断言默认行为本身</b>：它证明默认链确实生效，从而说明
 * {@code PaySecurityConfig} 不是多余的，并防止将来 Boot 升级后默认行为变化却无人察觉。</p>
 */
@SpringBootTest(
        classes = PayWebProbeApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.config.name=paywebprobe",
                // 探针只关心安全链，不加载真实 Nacos 配置；用 optional 导入 + 一个连不上的地址，
                // 既满足 Spring Cloud 的 config.import 校验，又让 Nacos 解析快速失败后忽略。
                "spring.config.import=optional:nacos:paywebprobe.yaml",
                "spring.cloud.nacos.config.server-addr=127.0.0.1:18848"
        })
@Import(PayChannelController.class)
class PayServiceDefaultSecurityChainTest {

    @LocalServerPort
    private int port;

    @MockitoBean
    private IPayChannelService channelService;

    private final RestTemplate rest = new RestTemplate();

    // 把 4xx/5xx 当普通响应返回，便于直接断言状态码与认证挑战头
    // （Spring 7 的 ResponseErrorHandler 只剩 hasError 一个抽象方法，可直接用 lambda）
    {
        rest.setErrorHandler(response -> false);
    }

    @Test
    void anonymousRequestIsRejectedBySpringBootDefaultChain() {
        given(channelService.list()).willReturn(List.of());

        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.APPLICATION_JSON));
        ResponseEntity<String> response = rest.exchange(
                url("/v2/pay-channels/list"),
                HttpMethod.GET,
                new HttpEntity<>(headers),
                String.class);

        assertThat(response.getStatusCode().value())
                .as("默认链要求所有请求认证：匿名请求应该在进入 controller 之前被 401")
                .isEqualTo(401);
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE))
                .as("默认链启用了 httpBasic，401 应带 WWW-Authenticate: Basic")
                .containsIgnoringCase("Basic");
        System.out.println("[probe-default-chain] GET /v2/pay-channels/list -> "
                + response.getStatusCode().value() + ", WWW-Authenticate="
                + response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE));
    }

    @Test
    void browserRequestIsRedirectedToLoginPage() throws Exception {
        // 默认链同时开了 formLogin 和 httpBasic：入口点会按请求是否偏好 HTML 分流。
        // RestTemplate 默认跟随 302，必须用不跟随重定向的客户端才能看到真实的 302 + Location。
        java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                .followRedirects(java.net.http.HttpClient.Redirect.NEVER)
                .build();
        java.net.http.HttpResponse<String> response = client.send(
                java.net.http.HttpRequest.newBuilder(java.net.URI.create(url("/v2/pay-channels/list")))
                        .header("Accept", "text/html")
                        .GET()
                        .build(),
                java.net.http.HttpResponse.BodyHandlers.ofString());

        System.out.println("[probe-default-chain] GET /v2/pay-channels/list (Accept: text/html) -> "
                + response.statusCode() + ", Location="
                + response.headers().firstValue("Location").orElse(null));
        assertThat(response.statusCode())
                .as("浏览器类请求（Accept: text/html）被 formLogin 的入口点 302 到默认登录页")
                .isEqualTo(302);
        assertThat(response.headers().firstValue("Location").orElse(""))
                .as("302 的 Location 应指向默认登录页 /login")
                .contains("/login");
    }

    private String url(String path) {
        return "http://localhost:" + port + path;
    }
}
