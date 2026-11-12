package com.tjxt.tjmedia.Config;

import com.tjxt.tjmedia.Enums.Platform;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * <p>
 * 平台配置，用于记录当前文件/媒资所使用的云平台。
 * </p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.platform")
public class PlatformProperties {

    /* 文件存储平台 */
    private Platform file;

    /* 媒资存储平台 */
    private Platform media;
}
