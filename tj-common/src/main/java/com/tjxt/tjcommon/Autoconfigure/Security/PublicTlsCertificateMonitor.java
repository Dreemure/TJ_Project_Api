package com.tjxt.tjcommon.Autoconfigure.Security;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;

import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * 公网入口证书的定时检查：真的去连一次，看服务端到底出示了哪张证书。
 *
 * <h2>为什么不读文件 / 不读 Secret</h2>
 * 入口证书在 Ingress 的 Secret 里，应用进程拿不到；即使拿到，也只能证明"Secret 里是这张"，
 * 证明不了"客户端实际收到的是这张"。而生产里真正的故障恰恰是两者不一致：
 * <ul>
 *   <li>Secret 换了证书，控制器没热加载；</li>
 *   <li>域名解析到了另一套环境，证书还是旧的；</li>
 *   <li>证书续期了，但 Ingress 引用的还是旧 Secret 名字。</li>
 * </ul>
 * 直接握手能一次性覆盖这三类问题。
 *
 * <h2>为什么不在 Gauge 回调里做探测</h2>
 * Prometheus 默认 15~30 秒抓一次，而一次 TLS 握手是**网络 I/O**。
 * 把 I/O 放进 Gauge 回调 = 每个抓取周期都把 scrape 拖慢甚至拖超时。
 * 所以这里是「定时刷新缓存、Gauge 只读缓存」。
 *
 * <h2>为什么不校验信任链</h2>
 * 这个检查只关心**到期时间**，不关心"这张证书是谁签的"——信任问题由浏览器/客户端负责，
 * 而且自签证书（学习环境）本来就验不过。所以用一个只记录证书、不做校验的 TrustManager。
 * 这正是它能在离线 kind 集群里照常工作的原因。
 */
public class PublicTlsCertificateMonitor implements InitializingBean, DisposableBean {

    private static final Log log = LogFactory.getLog(PublicTlsCertificateMonitor.class);

    private final List<String> endpoints;
    private final long warnBeforeDays;
    private final Duration interval;
    private final int timeoutMillis;

    private volatile Map<String, EndpointReport> cache = Collections.emptyMap();
    private ScheduledExecutorService scheduler;

    /**
     * 创建 TLS 证书检查器。
     *
     * @param properties 可绑定的组件配置
     */
    public PublicTlsCertificateMonitor(PublicTlsCheckProperties properties) {
        // 过滤空项：用 `${TJ_PUBLIC_TLS_ENDPOINTS:}` 这种写法时，未设置会得到一个空串，
        // 不过滤的话会多出一条"端点为空白"的 UNKNOWN 告警。
        this.endpoints = properties.getEndpoints().stream()
                .filter(endpoint -> endpoint != null && !endpoint.isBlank())
                .map(String::trim)
                .toList();
        this.warnBeforeDays = properties.getWarnBeforeDays();
        this.interval = properties.getCheckInterval();
        this.timeoutMillis = (int) properties.getTimeout().toMillis();
    }

    @Override
    public void afterPropertiesSet() {
        if (endpoints.isEmpty()) {
            log.warn("已启用公网入口证书检查，但没有配置任何端点（tj.security.public-tls.endpoints）");
            return;
        }
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "public-tls-certificate-monitor");
            thread.setDaemon(true);
            return thread;
        });
        // 首次探测延后一点：应用刚启动时，如果探测目标是"本机自己的 HTTPS 端口"，
        // web 服务器可能还没开始监听，会白白记一条"连接失败"。
        // 对外部入口（真实场景）这点延迟没有影响，但能让自测场景的首轮结果就是准的。
        long initialDelay = Math.min(10_000L, Math.max(1_000L, interval.toMillis()));
        long period = Math.max(1000L, interval.toMillis());
        executor.scheduleWithFixedDelay(this::refreshAndLog, initialDelay, period, TimeUnit.MILLISECONDS);
        this.scheduler = executor;
    }

    @Override
    public void destroy() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    /** 主动刷新一次（测试与排查用）。 */
    public void refreshNow() {
        refreshAndLog();
    }

    /**
     * 最近一次探测结果；还没测过则返回空列表。
     *
     * @return endpoint报表列表
     */
    public List<EndpointReport> reports() {
        return List.copyOf(cache.values());
    }

    /**
     * 单个端点的最近结果：给 Gauge 用，不触发网络 I/O。
     *
     * @param endpoint 待检查的服务地址
     * @return endpoint报表
     */
    public EndpointReport reportOf(String endpoint) {
        return cache.get(endpoint);
    }

    private void refreshAndLog() {
        try {
            Map<String, EndpointReport> next = new LinkedHashMap<>();
            for (String endpoint : endpoints) {
                next.put(endpoint, probe(endpoint));
            }
            cache = Collections.unmodifiableMap(next);
            logSummary(next.values());
        } catch (RuntimeException ex) {
            // 监控自己不能把应用带崩
            log.warn("公网入口证书检查出现异常：" + ex.getMessage());
        }
    }

    private EndpointReport probe(String endpoint) {
        String connect = endpoint;
        String sni = null;
        int at = endpoint.indexOf('@');
        if (at >= 0) {
            connect = endpoint.substring(0, at).trim();
            sni = endpoint.substring(at + 1).trim();
        }

        HostPort hostPort;
        try {
            hostPort = HostPort.parse(connect);
        } catch (RuntimeException ex) {
            return EndpointReport.unavailable(endpoint, "端点格式不对：" + ex.getMessage());
        }

        CapturingTrustManager trustManager = new CapturingTrustManager();
        try {
            X509Certificate certificate = fetch(hostPort, sni, trustManager);
            Instant notAfter = certificate.getNotAfter().toInstant();
            Instant now = Instant.now();
            long days = daysUntil(notAfter, now);
            return new EndpointReport(endpoint,
                    certificate.getSubjectX500Principal().getName(),
                    notAfter,
                    status(days, warnBeforeDays, notAfter, now),
                    days,
                    null);
        } catch (Exception ex) {
            return EndpointReport.unavailable(endpoint, describe(ex));
        }
    }

    /** 纯函数：给定剩余天数与阈值判定状态，便于单测覆盖边界。 */
    private static String status(long daysRemaining, long warnDays, Instant notAfter, Instant now) {
        if (notAfter.isBefore(now)) {
            return "EXPIRED";
        }
        if (daysRemaining <= 0) {
            return "WARNING";
        }
        return daysRemaining <= warnDays ? "WARNING" : "OK";
    }

    private static long daysUntil(Instant notAfter, Instant now) {
        return Duration.between(now, notAfter).toDays();
    }

    private X509Certificate fetch(HostPort hostPort, String sni, CapturingTrustManager trustManager)
            throws Exception {
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, new TrustManager[]{trustManager}, null);

        try (SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket()) {
            socket.connect(new InetSocketAddress(hostPort.host(), hostPort.port()), timeoutMillis);
            socket.setSoTimeout(timeoutMillis);

            SSLParameters parameters = socket.getSSLParameters();
            String serverName = sni != null && !sni.isBlank() ? sni : defaultSni(hostPort.host());
            if (serverName != null) {
                // 没有 SNI 时，多域名控制器会回默认证书 —— 于是"检查通过"但客户端其实是另一个域名，
                // 这类假阴性正是入口证书检查最该避免的。
                parameters.setServerNames(List.of(new SNIHostName(serverName)));
            }
            socket.setSSLParameters(parameters);
            socket.startHandshake();

            Certificate[] chain = trustManager.certificateChain();
            if (chain == null || chain.length == 0) {
                throw new IllegalStateException("握手成功但没有拿到服务端证书");
            }
            return (X509Certificate) chain[0];
        }
    }

    /** IP 字面量不能作为 SNI（RFC 6066 只允许主机名），此时不发 SNI。 */
    private static String defaultSni(String host) {
        return isIpLiteral(host) ? null : host;
    }

    private static boolean isIpLiteral(String host) {
        return host.matches("\\d{1,3}(\\.\\d{1,3}){3}") || host.contains(":");
    }

    private static String describe(Exception ex) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        if (root instanceof java.net.SocketTimeoutException) {
            return "连接或握手超时：" + root.getMessage();
        }
        if (root instanceof java.net.UnknownHostException) {
            return "无法解析主机：" + root.getMessage();
        }
        if (root instanceof java.io.IOException) {
            return "连接失败：" + root.getMessage();
        }
        return root.getClass().getSimpleName() + "：" + root.getMessage();
    }

    private void logSummary(java.util.Collection<EndpointReport> reports) {
        for (EndpointReport report : reports) {
            switch (report.status()) {
                case "EXPIRED" -> log.error("公网入口证书**已过期**（" + report.endpoint() + "，"
                        + report.subject() + "）。客户端现在会看到证书错误，立即续期并更新 Ingress Secret。");
                case "WARNING" -> log.warn("公网入口证书即将到期（" + report.endpoint() + "，剩余 "
                        + report.daysRemaining() + " 天，到期 " + report.notAfter() + "），请安排续期。");
                case "UNKNOWN" -> log.warn("公网入口证书无法检查（" + report.endpoint() + "）：" + report.error());
                default -> log.info("公网入口证书有效（" + report.endpoint() + "，剩余 "
                        + report.daysRemaining() + " 天，到期 " + report.notAfter() + "）");
            }
        }
    }

    /** 单个端点的检查结果。字段名即 actuator JSON 的字段名。 */
    public record EndpointReport(String endpoint,
                                 String subject,
                                 Instant notAfter,
                                 String status,
                                 long daysRemaining,
                                 String error) {

        static EndpointReport unavailable(String endpoint, String error) {
            return new EndpointReport(endpoint, null, null, "UNKNOWN", -1, error);
        }
    }

    /** 端点解析结果。 */
    record HostPort(String host, int port) {

        static HostPort parse(String value) {
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("端点为空白");
            }
            String input = value.trim();
            int colon = input.lastIndexOf(':');
            String host;
            String portText;
            if (input.startsWith("[") && colon > input.indexOf(']')) {
                // [::1]:443
                host = input.substring(1, input.indexOf(']'));
                portText = input.substring(colon + 1);
            } else if (colon > 0 && input.indexOf(':') == colon) {
                host = input.substring(0, colon);
                portText = input.substring(colon + 1);
            } else if (colon > 0) {
                // IPv6 不带方括号且没写端口：整体当主机名
                return new HostPort(input, 443);
            } else {
                host = input;
                portText = "443";
            }
            if (host.isBlank()) {
                throw new IllegalArgumentException("缺少主机名");
            }
            int port;
            try {
                port = Integer.parseInt(portText.trim());
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("端口不是数字：" + portText);
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("端口越界：" + port);
            }
            return new HostPort(host, port);
        }
    }

    /**
     * 只记录服务端证书、不做链校验的 TrustManager。
     *
     * <p>它让"自签证书"和"过期证书"都能走完握手 —— 否则这个检查永远只能在信任链完好时才有输出，
     * 而最需要它报警的场景（证书过期）恰恰会先被握手拒绝。
     */
    static final class CapturingTrustManager extends X509ExtendedTrustManager {

        private volatile Certificate[] chain;

        Certificate[] certificateChain() {
            return chain;
        }

        private void capture(X509Certificate[] certificates) {
            if (certificates != null && certificates.length > 0) {
                this.chain = certificates.clone();
            }
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {
            capture(chain);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) {
            capture(chain);
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, javax.net.ssl.SSLEngine engine) {
            capture(chain);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {
            // 不作为服务端使用
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) {
            // 不作为服务端使用
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, javax.net.ssl.SSLEngine engine) {
            // 不作为服务端使用
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
