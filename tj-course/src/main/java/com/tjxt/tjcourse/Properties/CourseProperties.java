package com.tjxt.tjcourse.Properties;


import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;
import org.springframework.context.annotation.Configuration;

/**
 * 承载{@code course}的配置属性。
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "course")
public class CourseProperties {

    @NestedConfigurationProperty
    private Media media;

    /**
     * 承载媒资处理过程中的数据与约定。
     */
    @Data
    public static class Media {
        //免费试看时间
        private Integer trailerDuration;
    }
}
