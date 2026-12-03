package com.tjxt.tjlearning.Config;

import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.handler.TableNameHandler;
import com.baomidou.mybatisplus.extension.plugins.inner.DynamicTableNameInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.DynamicTableNameJsqlParserInnerInterceptor;
import com.tjxt.tjlearning.Utils.TableInfoContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Map;

/**
 * 装配MyBatisconfiguration相关的 Spring 组件。
 */
@Configuration
public class MybatisConfiguration {

    /**
     * 向 Spring 容器提供MyBatisplus拦截器。
     *
     * @return MyBatisplus拦截器
     */
    @Bean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();

        DynamicTableNameJsqlParserInnerInterceptor dynamicTableNameInnerInterceptor =
                new DynamicTableNameJsqlParserInnerInterceptor();
        dynamicTableNameInnerInterceptor.setTableNameHandler((sql, tableName) -> {
            if ("points_board".equals(tableName)) {
                String targetTable = TableInfoContext.getInfo();
                return targetTable != null ? targetTable : tableName;
            }
            return tableName;
        });

        interceptor.addInnerInterceptor(dynamicTableNameInnerInterceptor);
        return interceptor;
    }
}
