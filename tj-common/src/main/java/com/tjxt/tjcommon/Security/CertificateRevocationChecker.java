package com.tjxt.tjcommon.Security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

import java.io.InputStream;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509CRL;
import java.security.cert.X509Certificate;
import java.time.Instant;

/**
 * 基于本地 CRL 的服务证书吊销检查器。
 *
 * <p>CRL 必须由配置的内部 CA 验证签名，并且不能过期。启用吊销能力后，
 * 文件缺失、签名错误或 CRL 过期都会采用失败关闭策略。</p>
 */
@Slf4j
public class CertificateRevocationChecker implements InitializingBean {

    private final MtlsSecurityProperties properties;
    private final ResourceLoader resourceLoader;
    private volatile X509CRL currentCrl;
    private volatile long loadedAtMillis;

    public CertificateRevocationChecker(
            MtlsSecurityProperties properties, ResourceLoader resourceLoader) {
        this.properties = properties;
        this.resourceLoader = resourceLoader;
    }

    @Override
    public void afterPropertiesSet() {
        if (properties.isEnabled() && properties.isCrlEnabled()) {
            refresh(true);
        }
    }

    public boolean isRevoked(X509Certificate certificate) {
        if (!properties.isEnabled() || !properties.isCrlEnabled()) {
            return false;
        }
        ensureFresh();
        X509CRL crl = currentCrl;
        if (crl == null) {
            throw new IllegalStateException("证书吊销列表不可用");
        }
        return crl.isRevoked(certificate);
    }

    private void ensureFresh() {
        long refreshMillis = properties.getCrlRefreshInterval().toMillis();
        if (currentCrl == null || System.currentTimeMillis() - loadedAtMillis >= refreshMillis) {
            refresh(false);
        }
    }

    private synchronized void refresh(boolean failOnError) {
        if (currentCrl != null
                && System.currentTimeMillis() - loadedAtMillis
                < properties.getCrlRefreshInterval().toMillis()) {
            return;
        }
        try {
            Resource caResource = resourceLoader.getResource(properties.getCaCertificate());
            Resource crlResource = resourceLoader.getResource(properties.getCrlFile());
            if (!caResource.exists() || !crlResource.exists()) {
                throw new IllegalStateException("mTLS CA 证书或 CRL 文件不存在");
            }
            X509Certificate caCertificate;
            X509CRL crl;
            try (InputStream caInput = caResource.getInputStream();
                 InputStream crlInput = crlResource.getInputStream()) {
                CertificateFactory factory = CertificateFactory.getInstance("X.509");
                caCertificate = (X509Certificate) factory.generateCertificate(caInput);
                crl = (X509CRL) factory.generateCRL(crlInput);
            }
            PublicKey caPublicKey = caCertificate.getPublicKey();
            crl.verify(caPublicKey);
            Instant now = Instant.now();
            if (crl.getNextUpdate() == null || crl.getNextUpdate().toInstant().isBefore(now)) {
                throw new IllegalStateException("CRL 已过期或缺少 nextUpdate");
            }
            if (crl.getThisUpdate() != null && crl.getThisUpdate().toInstant().isAfter(now.plusSeconds(300))) {
                throw new IllegalStateException("CRL thisUpdate 晚于当前时间");
            }
            currentCrl = crl;
            loadedAtMillis = System.currentTimeMillis();
            log.info("mTLS CRL 已加载：nextUpdate={}", crl.getNextUpdate().toInstant());
        } catch (Exception e) {
            if (failOnError) {
                throw new IllegalStateException("初始化 mTLS CRL 失败", e);
            }
            log.error("刷新 mTLS CRL 失败，本次请求按失败关闭处理", e);
            throw new IllegalStateException("mTLS CRL 刷新失败", e);
        }
    }
}
