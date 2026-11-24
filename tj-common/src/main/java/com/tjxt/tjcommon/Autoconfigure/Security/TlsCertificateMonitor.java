package com.tjxt.tjcommon.Autoconfigure.Security;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 内部 TLS 证书的「到期时间」监控。
 *
 * <h2>为什么要它</h2>
 * 叶证书默认只有 90 天。证书过期不会在启动时报错，而是在**握手阶段**报
 * {@code certificate expired}，表现为所有服务间调用突然 502 —— 排查时还很容易
 * 先怀疑网络或配置。更糟的是：能提前发现问题的 SSL metrics 自动配置在本仓库是被
 * {@code spring.autoconfigure.exclude} 关掉的（它会在证书缺失时让启动失败），
 * 于是「到期」这件事彻底没有信号。这里补上最小的那个信号。
 *
 * <h2>为什么直接读文件，而不是从 SslBundles 取</h2>
 * 走 {@code SslBundles} 只能拿到当前加载进内存的那一份，而这里要的是一个**独立**的检查：
 * 证书路径由启动时的探测结果给出（{@code tj.security.internal-tls.certificate-path}），
 * 即使某个自动配置把 bundle 换掉，这个检查仍然看的是磁盘上的真实文件。
 *
 * <h2>它提供三样东西</h2>
 * <ol>
 *   <li>启动完成时打一行剩余天数；</li>
 *   <li>每 6 小时复查一次，低于阈值（默认 30 天）打 WARN —— 日志侧可据此告警（本仓库用 Graylog）；</li>
 *   <li>{@link TlsCertificateEndpoint} 供人工查看，{@code TlsMonitorAutoConfiguration}
 *       里的 gauge 供 Prometheus 采集（{@code tls_certificate_remaining_days}）。</li>
 * </ol>
 */
public class TlsCertificateMonitor implements InitializingBean, DisposableBean {

    private static final Log log = LogFactory.getLog(TlsCertificateMonitor.class);
    private static final Duration CHECK_INTERVAL = Duration.ofHours(6);

    private final Path certificatePath;
    private final long warnDays;

    private ScheduledExecutorService scheduler;

    public TlsCertificateMonitor(Path certificatePath, long warnDays) {
        this.certificatePath = certificatePath;
        this.warnDays = warnDays;
    }

    @Override
    public void afterPropertiesSet() {
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "tls-certificate-monitor");
            thread.setDaemon(true);          // 不能拖住 JVM 退出
            return thread;
        });
        long initialDelay = CHECK_INTERVAL.toMillis();
        executor.scheduleWithFixedDelay(this::checkAndLog,
                initialDelay, CHECK_INTERVAL.toMillis(), TimeUnit.MILLISECONDS);
        this.scheduler = executor;
        // 启动即查一次：镜像刚滚起来时最需要知道「这证书还剩几天」
        checkAndLog();
    }

    @Override
    public void destroy() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    /** 当前证书的检查结果；读不到证书时返回不可用状态，而不是抛异常（监控不能自己先挂）。 */
    public CertificateReport report() {
        if (certificatePath == null || !Files.isRegularFile(certificatePath)) {
            return new CertificateReport(certificatePath == null ? "" : certificatePath.toString(),
                    "unknown", null, "UNKNOWN", "证书文件不存在");
        }
        try (InputStream in = Files.newInputStream(certificatePath)) {
            X509Certificate certificate =
                    (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
            Instant notAfter = certificate.getNotAfter().toInstant();
            long days = daysUntil(notAfter, Instant.now());
            return new CertificateReport(certificatePath.toString(),
                    certificate.getSubjectX500Principal().getName(),
                    notAfter, status(days, warnDays, notAfter, Instant.now()),
                    days + " 天");
        } catch (Exception ex) {
            return new CertificateReport(certificatePath.toString(),
                    "unknown", null, "UNKNOWN", "解析失败：" + ex.getMessage());
        }
    }

    /** 纯函数：给定剩余天数与阈值判定状态，便于单测覆盖边界。 */
    static String status(long daysRemaining, long warnDays, Instant notAfter, Instant now) {
        if (notAfter.isBefore(now)) {
            return "EXPIRED";
        }
        if (daysRemaining <= 0) {
            return "WARNING";
        }
        return daysRemaining <= warnDays ? "WARNING" : "OK";
    }

    static long daysUntil(Instant notAfter, Instant now) {
        return Duration.between(now, notAfter).toDays();
    }

    private void checkAndLog() {
        if (log.isDebugEnabled()) {
            log.debug("检查内部 TLS 证书：" + certificatePath);
        }
        CertificateReport report = report();
        switch (report.status()) {
            case "EXPIRED" -> log.error("内部 TLS 证书**已过期**（" + report.certificatePath() + "，"
                    + report.subject() + "），服务间调用会开始失败。立即轮换：docker/tls/gen-internal-pki.ps1 -Force");
            case "WARNING" -> log.warn("内部 TLS 证书即将到期（" + report.certificatePath() + "，"
                    + report.remainingDays() + "），请安排轮换：docker/tls/gen-internal-pki.ps1 -Force");
            case "UNKNOWN" -> log.warn("内部 TLS 证书无法检查（" + report.certificatePath() + "）：" + report.remainingDays());
            default -> log.info("内部 TLS 证书有效，剩余 " + report.remainingDays()
                    + "（到期 " + report.notAfter() + "）");
        }
    }

    /** 证书检查结果。字段名即 actuator JSON 的字段名，保持可读。 */
    public record CertificateReport(String certificatePath,
                                    String subject,
                                    Instant notAfter,
                                    String status,
                                    String remainingDays) {
    }
}
