package com.tjxt.tjgateway.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * DPoP 请求校验配置（{@code tj.sign.*}）。
 *
 * <p>网关层面的 DPoP 校验默认对所有路由全局生效，不再依赖开关或路径白名单：
 * 只要请求携带 {@code Authorization} 访问令牌就必须同时提供合法的 {@code DPoP} proof，
 * 客户端公钥内嵌在 proof 的 {@code jwk} 头里，令牌通过 {@code cnf.jkt} 绑定。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.sign")
public class SignProperties {

    /**
     * 时间戳允许的偏差（秒）。
     * <p>300 秒是常见取值：既能容忍移动端时钟的小幅漂移，又把重放窗口压到可接受范围。
     * 调小会因设备时钟不准而误拒，调大则放大重放风险。
     */
    private long timestampWindowSeconds = 300;
}
