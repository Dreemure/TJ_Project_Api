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
 * 从 TLS 会话证书读取调用方 CN，按允许列表决定是否放行 RPC。
 * <p>不信任调用方自填的 Metadata 身份；授权检查在业务执行前完成。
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
