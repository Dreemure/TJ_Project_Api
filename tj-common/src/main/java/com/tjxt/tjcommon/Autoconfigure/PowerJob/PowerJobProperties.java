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
    private String storeStrategy = "DISK";   // 枚举是 DISK/FILE，小写会 No enum constant（实测踩过）
    private int maxResultLength = 8192;
    private int maxAppendedWfContextLength = 8192;
    private int maxLightweightTaskNum = 1024;
    private int maxHeavyweightTaskNum = 64;
    private boolean allowLazyConnectServer = false;
}
