package com.tjxt.tjcommon.Autoconfigure.Security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 内部 TLS 证书监控的配置。
 *
 * <p>{@code certificatePath} 不是让人手工填的：它由
 * {@link InternalTlsEnvironmentPostProcessor} 在启用 TLS 时把探测到的真实路径写进来，
 * 所以这里不需要重复一遍「去哪个目录找证书」的逻辑。
 */
@ConfigurationProperties(prefix = "tj.security.internal-tls")
public class TlsMonitorProperties {

    /** 探测得到的服务证书路径（由启动前的探测写入）。 */
    private String certificatePath;

    /** 剩余天数低于该值时进入 WARNING；默认 30 天，够走一次轮换流程。 */
    private long warnBeforeDays = 30;

    public String getCertificatePath() {
        return certificatePath;
    }

    public void setCertificatePath(String certificatePath) {
        this.certificatePath = certificatePath;
    }

    public long getWarnBeforeDays() {
        return warnBeforeDays;
    }

    public void setWarnBeforeDays(long warnBeforeDays) {
        this.warnBeforeDays = warnBeforeDays;
    }
}
