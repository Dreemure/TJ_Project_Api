package com.tjxt.tjmicroservice.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按证书服务身份配置 gRPC 调用允许列表，默认不启用。
 * <p>启用前确保调用方都已配置客户端证书；mTLS 验证身份，允许列表决定可调用的服务。
 */
@Data
@ConfigurationProperties(prefix = "tj.mtls")
public class CallerAuthorizationProperties {

    /**
     * 是否启用调用方授权。
     * <p>开启前提：mTLS 已启用（{@code TJ_TLS_ENABLED=true}）、且所有调用方都有证书。
     */
    private boolean enabled = false;

    /**
     * 是否强制要求"调用方必须带证书"。
     * <p>默认 true。设为 false 只在一种场景下有意义：<b>灰度期间</b>某些调用方还没证书，
     * 此时会记录警告并放行，而不是拒绝。⚠️ 生产环境不要长期留 false —— 那等于关掉了这层防护。
     */
    private boolean requireCertificate = true;

    /** 通用允许列表：对所有 gRPC 方法生效（在 {@link #rules} 未匹配到时使用） */
    private List<String> defaultAllowedCallers = List.of();

    /**
     * 按"被调用的 gRPC 服务"配置允许的调用方。
     *
     * <p>key = gRPC 服务名（如 {@code AuthService}、{@code CourseService}），
     * value = 允许调用它的服务 CN 列表（如 {@code [gateway-service]}）。</p>
     *
     * <p>支持通配符：{@code *} 表示任意已认证服务（用于确实需要被多方调用的公共服务）。</p>
     */
    private Map<String, List<String>> rules = new LinkedHashMap<>();

    /** 是否把每次成功/被拒的判定记进日志（调试期开，稳定后可关以减日志量） */
    private boolean logDecisions = true;

    /**
     * 判断某个调用方是否有权调用某个 gRPC 服务。
     *
     * @param grpcServiceName gRPC 服务名（{@code call.getMethodDescriptor().getServiceName()}）
     * @param callerCn        调用方证书里的 CN
     * @return 是否放行
     */
    public boolean isAllowed(String grpcServiceName, String callerCn) {
        if (callerCn == null || callerCn.isBlank()) {
            return false;
        }
        List<String> allowed = rules.get(grpcServiceName);
        if (allowed == null) {
            // 未配置的服务：用通用列表。
            // 刻意**不用**"未配置就放行" —— 那会让"漏配"变成漏洞（新增服务默认对所有人开放）。
            allowed = defaultAllowedCallers;
        }
        if (allowed == null || allowed.isEmpty()) {
            // 没配任何规则 → 拒绝。安全默认值应当是"拒绝"，而不是"放行"。
            return false;
        }
        for (String pattern : allowed) {
            if ("*".equals(pattern) || pattern.equalsIgnoreCase(callerCn)) {
                return true;
            }
        }
        return false;
    }
}
