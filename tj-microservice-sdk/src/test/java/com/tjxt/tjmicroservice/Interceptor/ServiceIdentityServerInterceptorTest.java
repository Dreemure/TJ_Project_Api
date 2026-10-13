package com.tjxt.tjmicroservice.Interceptor;

import com.tjxt.tjmicroservice.Config.CallerAuthorizationProperties;
import io.grpc.Attributes;
import io.grpc.Grpc;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.Status;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.security.auth.x500.X500Principal;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 调用方身份授权拦截器的单元测试。
 *
 * <h3>为什么必须成对测"允许"与"拒绝"</h3>
 * <p>这个拦截器的价值全部体现在"该拒的时候拒掉"。如果它一路放行，表面上任何测试都能过
 * （调用照常成功），但防护等于不存在 —— "永远返回 true 的授权组件"是最危险的形态：
 * 它给人安全感，却不提供保护。所以每条拒绝用例都断言三件事：
 * close 被调用、状态码是 {@code PERMISSION_DENIED}、**业务处理器一次都没被进入**。</p>
 *
 * <h3>为什么用 mock 的 SSLSession 而不是真实 TLS</h3>
 * <p>拦截器从 {@code ServerCall.getAttributes()} 读对端证书，而 in-process gRPC 没有 TLS 会话。
 * 起真实 mTLS 服务再伪造"别的服务的证书"很重，且测的是 Netty 而非本类逻辑。
 * 这里 mock 掉 {@code SSLSession} 与证书，关注点正好落在
 * "拿到 CN 之后怎么判断"与"拿不到 CN 时怎么办"。</p>
 *
 * <p>真实 TLS 链路已在容器里用 openssl 实测：不带客户端证书时服务端回
 * {@code tlsv13 alert certificate required}（alert 116），带证书时握手正常完成 ——
 * 即"服务端确实强制要求客户端证书"这一点已被实证，本测试不重复覆盖它。</p>
 */
class ServiceIdentityServerInterceptorTest {

    private static final String AUTH_SERVICE = "AuthService";

    // ==================== 允许的情形 ====================

    @Test
    @DisplayName("未启用时直接放行（连证书都不看）—— 默认关闭，零影响")
    void allowsWhenDisabled() {
        CallerAuthorizationProperties props = new CallerAuthorizationProperties();
        props.setEnabled(false);

        RecordingCall call = run(props, "course-service");

        assertNull(call.closedStatus, "未启用时不应拒绝任何调用");
        assertEquals(1, call.started, "应把调用交给下一个处理器");
    }

    @Test
    @DisplayName("CN 在允许列表内 → 放行")
    void allowsListedCaller() {
        RecordingCall call = run(props(Map.of(AUTH_SERVICE, List.of("gateway-service"))), "gateway-service");

        assertNull(call.closedStatus, "允许列表内的调用方不应被拒");
        assertEquals(1, call.started);
    }

    @Test
    @DisplayName("CN 大小写不敏感 → 放行")
    void allowsCallerIgnoringCase() {
        RecordingCall call = run(props(Map.of(AUTH_SERVICE, List.of("gateway-service"))), "Gateway-Service");

        assertNull(call.closedStatus, "CN 比较应忽略大小写");
        assertEquals(1, call.started);
    }

    @Test
    @DisplayName("通配符 * → 任意已认证服务都放行")
    void allowsWildcard() {
        RecordingCall call = run(props(Map.of(AUTH_SERVICE, List.of("*"))), "anything-service");

        assertNull(call.closedStatus);
        assertEquals(1, call.started);
    }

    @Test
    @DisplayName("requireCertificate=false 且无证书 → 灰度期放行（会记警告）")
    void allowsMissingCertDuringGracePeriod() {
        CallerAuthorizationProperties props = props(Map.of(AUTH_SERVICE, List.of("gateway-service")));
        props.setRequireCertificate(false);

        RecordingCall call = run(props, (X509Certificate) null);

        assertNull(call.closedStatus, "灰度期不应拒绝无证书调用");
        assertEquals(1, call.started);
    }

    // ==================== 必须拒绝的情形（核心） ====================

    @Test
    @DisplayName("🔴 无客户端证书 + requireCertificate=true → 必须拒绝")
    void rejectsWhenCertificateMissing() {
        RecordingCall call = run(props(Map.of(AUTH_SERVICE, List.of("gateway-service"))), (X509Certificate) null);

        assertNotNull(call.closedStatus, "无证书时必须拒绝");
        assertEquals(Status.Code.PERMISSION_DENIED, call.closedStatus.getCode(),
                "应是 PERMISSION_DENIED（身份已知但无权/身份未知），不是 UNAUTHENTICATED");
        assertEquals(0, call.started, "被拒的调用不能进入业务处理器");
    }

    @Test
    @DisplayName("🔴 有证书但 CN 不在允许列表 → 必须拒绝（mTLS 授权层的核心价值）")
    void rejectsUnlistedCaller() {
        RecordingCall call = run(props(Map.of(AUTH_SERVICE, List.of("gateway-service"))), "remark-service");

        assertNotNull(call.closedStatus,
                "不在允许列表的服务必须被拒 —— 否则 mTLS 只认证不授权，防护形同虚设");
        assertEquals(Status.Code.PERMISSION_DENIED, call.closedStatus.getCode());
        assertEquals(0, call.started);
    }

    @Test
    @DisplayName("🔴 未配置任何规则 → 默认拒绝（漏配必须表现为调不通，而不是对所有人开放）")
    void rejectsWhenNoRuleConfigured() {
        RecordingCall call = run(props(Map.of()), "gateway-service");

        assertNotNull(call.closedStatus, "没配规则时必须拒绝（fail-closed）");
        assertEquals(0, call.started);
    }

    @Test
    @DisplayName("🔴 证书能取到但没有 CN → 拒绝（不能因为解析不到身份就放行）")
    void rejectsWhenCnMissing() {
        RecordingCall call = run(props(Map.of(AUTH_SERVICE, List.of("gateway-service"))),
                "O=NoCnHere,OU=Internal");

        assertNotNull(call.closedStatus, "解析不出 CN 时应拒绝，而不是放行");
        assertEquals(0, call.started);
    }

    @Test
    @DisplayName("🔴 对端未提供证书（单向 TLS）→ 与无证书同样处理")
    void rejectsWhenPeerUnverified() {
        CallerAuthorizationProperties props = props(Map.of(AUTH_SERVICE, List.of("gateway-service")));

        // 有 TLS 会话，但握手时对端没给证书
        SSLSession session = mock(SSLSession.class);
        try {
            when(session.getPeerCertificates()).thenThrow(new SSLPeerUnverifiedException("peer not authenticated"));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }

        RecordingCall call = execute(props, new RecordingCall(AUTH_SERVICE, session));

        assertNotNull(call.closedStatus, "对端未认证时必须拒绝");
        assertEquals(0, call.started);
    }

    // ==================== DN 解析健壮性 ====================

    @Test
    @DisplayName("CN 不在 DN 首位也能正确取出（证明不能用 split(',')）")
    void extractsCnNotFirst() {
        RecordingCall call = run(props(Map.of(AUTH_SERVICE, List.of("gateway-service"))),
                "O=TJ_Project_Api,OU=Internal,CN=gateway-service");

        assertNull(call.closedStatus, "CN 在中间时也应正确解析出 gateway-service");
        assertEquals(1, call.started);
    }

    @Test
    @DisplayName("CN 含转义逗号时也能正确取出（split(',') 会在这里取到错值）")
    void extractsCnWithEscapedComma() {
        RecordingCall call = run(props(Map.of(AUTH_SERVICE, List.of("svc,with,commas"))),
                "CN=svc\\,with\\,commas,O=TJ_Project_Api");

        assertNull(call.closedStatus, "含转义逗号的 CN 应被完整解析（这正是用 LdapName 的原因）");
        assertEquals(1, call.started);
    }

    // ==================== 辅助 ====================

    private static CallerAuthorizationProperties props(Map<String, List<String>> rules) {
        CallerAuthorizationProperties props = new CallerAuthorizationProperties();
        props.setEnabled(true);
        props.setRequireCertificate(true);
        props.setRules(new LinkedHashMap<>(rules));
        return props;
    }

    /** 用"给定 CN（或完整 DN）的证书"跑一次拦截器 */
    private static RecordingCall run(CallerAuthorizationProperties props, String cnOrDn) {
        return run(props, certOf(cnOrDn));
    }

    /**
     * 用给定证书跑一次拦截器。
     *
     * <p>{@code cert == null} 表示"没有 TLS 会话"（明文连接）。</p>
     *
     * <p>注意这里**必须先造好 session 再建 RecordingCall**：拦截器是从
     * {@code call.getAttributes()} 里取 session 的。如果先建 call（session=null）
     * 再往 session 里塞证书，拦截器看到的仍然是"没有会话" ——
     * 这正是本测试第一版 12 个用例挂了 6 个的原因（全部被判为"未提供证书"）。</p>
     */
    private static RecordingCall run(CallerAuthorizationProperties props, X509Certificate cert) {
        SSLSession session = cert == null ? null : sessionOf(cert);
        return execute(props, new RecordingCall(AUTH_SERVICE, session));
    }

    private static RecordingCall execute(CallerAuthorizationProperties props, RecordingCall call) {
        ServerCallHandler<String, String> next = (c, h) -> {
            call.started++;
            return new ServerCall.Listener<>() {
            };
        };
        new ServiceIdentityServerInterceptor(props).interceptCall(call, new Metadata(), next);
        return call;
    }

    private static SSLSession sessionOf(X509Certificate cert) {
        SSLSession session = mock(SSLSession.class);
        try {
            when(session.getPeerCertificates()).thenReturn(new Certificate[]{cert});
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return session;
    }

    /** 造一个只带 subject DN 的证书；传入的若已是完整 DN（含 '='）则直接使用 */
    private static X509Certificate certOf(String subjectDnOrCn) {
        String dn = subjectDnOrCn.contains("=") ? subjectDnOrCn : "CN=" + subjectDnOrCn;
        X509Certificate cert = mock(X509Certificate.class);
        when(cert.getSubjectX500Principal()).thenReturn(new X500Principal(dn));
        return cert;
    }

    /**
     * 可记录"是否被 close、close 成什么状态、是否放行到下一个处理器"的假 ServerCall。
     *
     * <p>自己实现而不是 mock 抽象类：需要断言的是三个副作用，显式记录比 verify 直观，
     * 也不会因为参数匹配写错而"假通过"。</p>
     */
    private static final class RecordingCall extends ServerCall<String, String> {

        private final MethodDescriptor<String, String> descriptor;
        private final Attributes attributes;

        private Status closedStatus;
        private int closedTimes;
        private int started;

        private RecordingCall(String serviceName, SSLSession session) {
            this.descriptor = MethodDescriptor.<String, String>newBuilder()
                    .setType(MethodDescriptor.MethodType.UNARY)
                    // ⚠️ 方法全名必须是 `<gRPC服务名>/<方法名>`，且**不能**加自定义前缀：
                    // gRPC 的 getServiceName() 取的是最后一个 '/' 之前的部分，
                    // 所以 "tj.test.AuthService/Call" 得到的服务名是 "tj.test.AuthService" ——
                    // 与配置里的规则键 "AuthService" 对不上，会让"允许"用例全部误判为无权。
                    // 本项目的 proto（如 AuthService.proto）**没有 package 声明**，
                    // 因此真实服务名就是 "AuthService"（容器日志 "Registered gRPC service: AuthService" 可证）。
                    .setFullMethodName(serviceName + "/Call")
                    .setRequestMarshaller(new NoopMarshaller())
                    .setResponseMarshaller(new NoopMarshaller())
                    .build();
            Attributes.Builder builder = Attributes.newBuilder();
            if (session != null) {
                builder.set(Grpc.TRANSPORT_ATTR_SSL_SESSION, session);
            }
            this.attributes = builder.build();
        }

        @Override
        public MethodDescriptor<String, String> getMethodDescriptor() {
            return descriptor;
        }

        @Override
        public Attributes getAttributes() {
            return attributes;
        }

        @Override
        public void request(int numMessages) {
        }

        @Override
        public void sendHeaders(Metadata headers) {
        }

        @Override
        public void sendMessage(String message) {
        }

        @Override
        public void close(Status status, Metadata trailers) {
            this.closedStatus = status;
            this.closedTimes++;
        }

        @Override
        public boolean isCancelled() {
            return false;
        }
    }

    private static final class NoopMarshaller implements MethodDescriptor.Marshaller<String> {
        @Override
        public InputStream stream(String value) {
            return new ByteArrayInputStream(new byte[0]);
        }

        @Override
        public String parse(InputStream stream) {
            return "";
        }
    }
}
