package com.tjxt.tjgateway.Auth;

import com.tjxt.tjgateway.Config.SignProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 验证 DpopFilter 默认无条件装配生效，不再依赖 tj.sign.enabled 开关。
 */
class SignEnableConditionTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            // DpopFilter 依赖它；mock 足够 —— 本测试不会真的发 Redis 命令
            .withBean("reactiveStringRedisTemplate", ReactiveStringRedisTemplate.class,
                    () -> mock(ReactiveStringRedisTemplate.class))
            .withUserConfiguration(SignProperties.class, DpopFilter.class);

    @Test
    @DisplayName("默认配置（无任何开关）：DpopFilter 自动创建并生效")
    void enabledByDefaultWithoutProperty() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(DpopFilter.class);
        });
    }
}
