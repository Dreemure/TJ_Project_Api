package com.tjxt.tjcommon.Autoconfigure.Mybatis;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.PluginUtils;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.*;
import com.tjxt.tjcommon.Utils.TableNameContext;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.mapping.SqlCommandType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.sql.Connection;

/**
 * 注册 MyBatis-Plus 插件与审计字段填充器。
 * <p>动态分表默认关闭，启用后按 TableNameContext 或配置后缀选表。
 */
@Slf4j
@Configuration
@ConditionalOnClass({MybatisPlusInterceptor.class, BaseMapper.class})
@EnableConfigurationProperties(MybatisPlusConfig.DynamicTableProperties.class)
public class MybatisPlusConfig {

    /**
     * MyBatis-Plus 插件链。
     * @param tableProperties 组件初始化使用的动态表配置
     * @return MyBatisplus拦截器
     */
    @Bean
    @ConditionalOnMissingBean(MybatisPlusInterceptor.class)
    public MybatisPlusInterceptor mybatisPlusInterceptor(DynamicTableProperties tableProperties) {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();

        // 1. 动态表名（默认关闭；开启后按 TableNameContext/default-suffix 拼后缀）
        if (tableProperties.isEnabled()) {
            interceptor.addInnerInterceptor(new DynamicTableNameInnerInterceptor((sql, tableName) -> {
                String suffix = TableNameContext.getYear();
                if (!StringUtils.hasText(suffix)) {
                    suffix = tableProperties.getDefaultSuffix();
                }
                if (!StringUtils.hasText(suffix)) {
                    return tableName;
                }
                String normalized = suffix.startsWith("_") ? suffix : "_" + suffix;
                return tableName + normalized;
            }));
            log.info("已开启 MyBatis-Plus 动态表名，默认后缀：{}", tableProperties.getDefaultSuffix());
        }

        // 2. 数据变更记录（批量更新上限保护）
        DataChangeRecorderInnerInterceptor dataInterceptor = new DataChangeRecorderInnerInterceptor();
        dataInterceptor.setBatchUpdateLimit(1000).openBatchUpdateLimitation();
        interceptor.addInnerInterceptor(dataInterceptor);

        // 3. 分页
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.MYSQL));

        // 4. 乐观锁
        interceptor.addInnerInterceptor(new OptimisticLockerInnerInterceptor());

        // 5. 更新和删除继续检查 SQL。后台列表允许不筛选，分页的 SELECT/count 可能没有 WHERE。
        interceptor.addInnerInterceptor(new IllegalSQLInnerInterceptor() {
            @Override
            public void beforePrepare(StatementHandler statement, Connection connection, Integer timeout) {
                SqlCommandType command = PluginUtils.mpStatementHandler(statement).mappedStatement().getSqlCommandType();
                if (command == SqlCommandType.UPDATE || command == SqlCommandType.DELETE) {
                    super.beforePrepare(statement, connection, timeout);
                }
            }
        });

        return interceptor;
    }

    /**
     * 审计字段自动填充（创建人/更新人、创建时间/更新时间）。
     * <p>业务服务可实现自己的 MetaObjectHandler Bean 覆盖本实现。
     * @return metaobject处理器
     */
    @Bean
    @ConditionalOnMissingBean(MetaObjectHandler.class)
    public MetaObjectHandler metaObjectHandler() {
        return new MyBatisAutoFillHandler();
    }

    /**
     * 动态表名配置。
     */
    @Getter
    @Setter
    @ConfigurationProperties(prefix = "tj.mybatis.dynamic-table")
    public static class DynamicTableProperties {

        /** 是否开启动态表名（默认关闭，避免误拼表后缀） */
        private boolean enabled = false;

        /** TableNameContext 中没有年份时使用的默认后缀，如 _2024；为空表示不加后缀 */
        private String defaultSuffix;
    }
}
