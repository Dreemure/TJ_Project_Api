package com.tjxt.tjmicroservice.Interceptor;

import com.tjxt.tjcommon.Security.CertificateRevocationChecker;
import com.tjxt.tjmicroservice.Config.CallerAuthorizationProperties;
import io.grpc.Grpc;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import lombok.extern.slf4j.Slf4j;
import org.springframework.grpc.server.GlobalServerInterceptor;

import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;

/**
 * 调用方身份授权拦截器（mTLS 的"授权"那一半）。
 *
 * <h3>解决什么问题</h3>
 * <p>启用 mTLS 后，服务间通信会校验对端证书 —— 但它只校验<b>证书是否由内部 CA 签发</b>。
 * 于是任何<b>合法</b>服务都能调任何其他服务：被攻破的 {@code remark-service}
 * 可以拿自己的真证书去调 {@code auth-service}。mTLS 全程放行，因为它问的问题
 * 只是"你是不是我们自己人"，不是"你有没有权调这个接口"。</p>
 *
 * <p>本拦截器补上后者：从 TLS 会话里取调用方证书的 <b>CN</b>（服务身份），
 * 查 {@link CallerAuthorizationProperties} 里的允许列表，不在列表就拒绝。</p>
 *
 * <h3>为什么从 TLS 会话取，而不是从 Metadata 取</h3>
 * <p>因为 Metadata 是<b>调用方自己写的</b>。如果从 Metadata 读"我是谁"，
 * 攻击者只要填一个 {@code caller=gateway-service} 就绕过了 —— 那正是我们要防的事。
 * TLS 会话里的对端证书由握手过程产生，<b>调用方无法伪造</b>（它必须持有对应私钥）。</p>
 *
 * <h3>与既有拦截器的关系</h3>
 * <p>本拦截器只做"调用方是否有权调本服务"，与
 * {@code RequestIdServerInterceptor}（链路追踪）、{@code UserRelayServerInterceptor}（登录用户透传）
 * 职责独立。它必须<b>早于业务逻辑</b>生效，所以判断放在 {@code interceptCall} 里 ——
 * 那里是唯一能在调用真正开始前拒绝的位置（用 {@code call.close} 直接结束调用）。</p>
 */
@Slf4j
@GlobalServerInterceptor
public class ServiceIdentityServerInterceptor implements ServerInterceptor {

    private final CallerAuthorizationProperties properties;
    private final CertificateRevocationChecker revocationChecker;

    public ServiceIdentityServerInterceptor(CallerAuthorizationProperties properties) {
        this(properties, null);
    }

    public ServiceIdentityServerInterceptor(
            CallerAuthorizationProperties properties,
            CertificateRevocationChecker revocationChecker) {
        this.properties = properties;
        this.revocationChecker = revocationChecker;
    }

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call,
            Metadata headers,
            ServerCallHandler<ReqT, RespT> next) {

        if (!properties.isEnabled()) {
            return next.startCall(call, headers);
        }

        String serviceName = call.getMethodDescriptor().getServiceName();
        String methodName = call.getMethodDescriptor().getFullMethodName();
        X509Certificate certificate = resolvePeerCertificate(call);
        String callerCn = certificate == null ? null : extractCn(certificate);

        // 1. 调用方没带证书
        if (callerCn == null) {
            if (properties.isRequireCertificate()) {
                reject(call, serviceName, methodName, null, "调用方未提供客户端证书");
                return new ServerCall.Listener<>() {
                };
            }
            // 灰度期：不强制证书时记警告放行（生产不应长期如此）
            log.warn("mTLS 调用方未带证书，已放行（tj.mtls.require-certificate=false）：method={}", methodName);
            return next.startCall(call, headers);
        }

        // 2. 已配置 CRL 时必须确认证书没有进入吊销列表
        if (revocationChecker != null) {
            try {
                if (revocationChecker.isRevoked(certificate)) {
                    reject(call, serviceName, methodName, callerCn, "调用方证书已被吊销");
                    return new ServerCall.Listener<>() {
                    };
                }
            } catch (IllegalStateException e) {
                reject(call, serviceName, methodName, callerCn, "调用方证书吊销状态不可确认");
                return new ServerCall.Listener<>() {
                };
            }
        }

        // 3. 查允许列表
        if (!properties.isAllowed(serviceName, callerCn)) {
            reject(call, serviceName, methodName, callerCn, "调用方无权访问该服务");
            return new ServerCall.Listener<>() {
            };
        }

        if (properties.isLogDecisions()) {
            log.debug("mTLS 调用方授权通过：caller={}, service={}", callerCn, serviceName);
        }
        return next.startCall(call, headers);
    }

    /**
     * 从 gRPC 的 TLS 会话里取对端证书的 CN。
     *
     * @return CN；没有 TLS 会话（明文连接）或对端未提供证书时返回 null
     */
    private X509Certificate resolvePeerCertificate(ServerCall<?, ?> call) {
        try {
            SSLSession sslSession = call.getAttributes().get(Grpc.TRANSPORT_ATTR_SSL_SESSION);
            if (sslSession == null) {
                // 明文连接（TLS 未启用）。这里返回 null 让上层决定：强制证书则拒，否则放行。
                return null;
            }
            Certificate[] peerCertificates = sslSession.getPeerCertificates();
            if (peerCertificates == null || peerCertificates.length == 0) {
                return null;
            }
            if (!(peerCertificates[0] instanceof X509Certificate x509)) {
                return null;
            }
            return x509;
        } catch (SSLPeerUnverifiedException e) {
            // 对端没提供证书（只做了单向 TLS）—— 与"明文连接"同样处理
            return null;
        } catch (Exception e) {
            log.warn("解析调用方证书失败，按未认证处理", e);
            return null;
        }
    }

    /**
     * 从 X.509 主题里取 CN。
     *
     * <p>用 {@code LdapName} 解析而不是字符串 {@code split(",")}：DN 里可能含转义逗号
     * （如 {@code CN=a\,b}），简单切分会取到错的值。而且 DN 顺序不保证 CN 在最前。</p>
     */
    private String extractCn(X509Certificate cert) {
        try {
            javax.naming.ldap.LdapName ldapName = new javax.naming.ldap.LdapName(
                    cert.getSubjectX500Principal().getName());
            for (javax.naming.ldap.Rdn rdn : ldapName.getRdns()) {
                if ("CN".equalsIgnoreCase(rdn.getType())) {
                    return String.valueOf(rdn.getValue());
                }
            }
            return null;
        } catch (Exception e) {
            log.warn("解析证书 CN 失败：subject={}", cert.getSubjectX500Principal().getName(), e);
            return null;
        }
    }

    /**
     * 拒绝调用。
     *
     * <p>用 {@code PERMISSION_DENIED} 而不是 {@code UNAUTHENTICATED}：
     * 前者语义是"身份已知但无权"，后者是"未认证"。这里我们已经知道它是谁（CN），
     * 只是没权限 —— 用错码会让调用方以为该去刷新凭据，排查方向就跑偏了。</p>
     */
    private void reject(ServerCall<?, ?> call, String serviceName, String methodName,
                        String callerCn, String reason) {
        log.warn("mTLS 调用方被拒：caller={}, service={}, method={}, reason={}",
                callerCn == null ? "<无证书>" : callerCn, serviceName, methodName, reason);
        call.close(Status.PERMISSION_DENIED.withDescription(reason), new Metadata());
    }
}
