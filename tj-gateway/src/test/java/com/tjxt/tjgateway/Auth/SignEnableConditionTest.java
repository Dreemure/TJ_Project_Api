package com.tjxt.tjgateway.Auth;

import com.tjxt.tjgateway.Config.SignProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 验证 tj.sign.enabled 是 DpopFilter 的唯一装配开关：关闭时零 Bean，开启时创建。
 */
class SignEnableConditionTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            // DpopFilter 依赖它；mock 足够 —— 本测试不会真的发 Redis 命令
            .withBean("reactiveStringRedisTemplate", ReactiveStringRedisTemplate.class,
                    () -> mock(ReactiveStringRedisTemplate.class))
            .withUserConfiguration(SignProperties.class, DpopFilter.class);

    @Test
    @DisplayName("tj.sign.enabled=false（默认值）：DpopFilter 不创建")
    void disabledByDefault() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(DpopFilter.class);
        });
    }

    @Test
    @DisplayName("tj.sign.enabled=true：DpopFilter 创建")
    void enabled() {
        runner.withPropertyValues("tj.sign.enabled=true").run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(DpopFilter.class);
        });
    }
}
