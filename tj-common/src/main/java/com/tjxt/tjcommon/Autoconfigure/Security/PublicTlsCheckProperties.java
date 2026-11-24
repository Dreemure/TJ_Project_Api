package com.tjxt.tjcommon.Autoconfigure.Security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 公网入口证书的定时探测配置。
 *
 * <p>和内部证书（{@link TlsCertificateMonitor} 读文件）不同，入口证书在 Ingress/K8s Secret 里，
 * 应用拿不到文件；而且真正要确认的是「**客户端实际看到的**那张证书」——
 * Secret 更新了但控制器没热加载、或者域名指向了另一张旧证书，都会在这条探测上暴露。
 *
 * <p>默认**关闭**：没有配置端点就不该有网络探测。
 */
@ConfigurationProperties(prefix = "tj.security.public-tls")
public class PublicTlsCheckProperties {

    /** 是否启用公网入口证书探测。 */
    private boolean enabled = false;

    /**
     * 要探测的端点，格式 {@code 主机:端口}，端口可省略（默认 443）。
     *
     * <p>需要覆盖 SNI 时写成 {@code 连接地址:端口@SNI 主机名}，例如：
     * <pre>
     * ingress-nginx-controller.ingress-nginx.svc:443@api.example.com
     * </pre>
     * 这样可以从集群内直连控制器，不必为了探测去走公网出口
     * （很多集群的 NetworkPolicy 并不允许服务访问外网）。
     */
    private List<String> endpoints = new ArrayList<>();

    /** 剩余天数低于该值时告警，默认 30 天，够走一次续期流程。 */
    private long warnBeforeDays = 30;

    /** 探测间隔，默认 6 小时（证书到期是"天"级别的事，没必要更频繁）。 */
    private Duration checkInterval = Duration.ofHours(6);

    /** 单次探测的连接 + 握手超时，默认 5 秒。 */
    private Duration timeout = Duration.ofSeconds(5);

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public List<String> getEndpoints() {
        return endpoints;
    }

    public void setEndpoints(List<String> endpoints) {
        this.endpoints = endpoints;
    }

    public long getWarnBeforeDays() {
        return warnBeforeDays;
    }

    public void setWarnBeforeDays(long warnBeforeDays) {
        this.warnBeforeDays = warnBeforeDays;
    }

    public Duration getCheckInterval() {
        return checkInterval;
    }

    public void setCheckInterval(Duration checkInterval) {
        this.checkInterval = checkInterval;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }
}
