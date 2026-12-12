package com.tjxt.tjcommon.Autoconfigure.PowerJob;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 承载{@code powerjob.worker}的配置属性。
 */
@Data
@ConfigurationProperties(prefix = "powerjob.worker")
public class PowerJobProperties {
    private boolean enabled = true;
    private String appName;
    private String serverAddress;
    private Integer port = 27777;
    private String protocol = "HTTP";   // PowerJob 枚举是 HTTP/HTTPS（大写），小写会 No enum constant（实测踩过）
    private String storeStrategy = "MEMORY";   // 枚举是 MEMORY/DISK（FILE 兼容映射为 DISK）；默认内存存储，避免 worker 依赖 H2
    private int maxResultLength = 8192;
    private int maxAppendedWfContextLength = 8192;
    private int maxLightweightTaskNum = 1024;
    private int maxHeavyweightTaskNum = 64;
    private boolean allowLazyConnectServer = false;
}
