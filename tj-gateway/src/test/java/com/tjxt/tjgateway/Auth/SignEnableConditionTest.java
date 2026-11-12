package com.tjxt.tjgateway.Auth;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.tjxt.tjgateway.Config.SignProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 验证签名开关同时控制过滤器和公钥解析器，关闭时不输出启用日志。
 * <p>保留开启时的日志正例，避免负向断言因日志配置错误而失效。
 */
class SignEnableConditionTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            // 两个类都依赖它；mock 足够 —— 本测试不会真的发 Redis 命令
            .withBean("reactiveStringRedisTemplate", ReactiveStringRedisTemplate.class,
                    () -> mock(ReactiveStringRedisTemplate.class))
            .withUserConfiguration(SignProperties.class, SignKeyResolver.class, RequestSignFilter.class);

    @Test
    @DisplayName("tj.sign.enabled=false（默认值）：两个 Bean 都不创建，且启动日志里没有「已启用」")
    void disabledByDefault() {
        LogCapture logs = LogCapture.attach(SignKeyResolver.class);
        try {
            runner.run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).doesNotHaveBean(SignKeyResolver.class);
                assertThat(context).doesNotHaveBean(RequestSignFilter.class);
                assertThat(logs.messages())
                        .noneMatch(message -> message.contains("请求签名验签已启用"));
            });
        } finally {
            logs.detach();
        }
    }

    @Test
    @DisplayName("tj.sign.enabled=true：两个 Bean 都创建，且日志里确实出现「已启用」（证明上一条的断言不是空转）")
    void enabled() {
        LogCapture logs = LogCapture.attach(SignKeyResolver.class);
        try {
            runner.withPropertyValues("tj.sign.enabled=true").run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context).hasSingleBean(SignKeyResolver.class);
                assertThat(context).hasSingleBean(RequestSignFilter.class);
                assertThat(logs.messages())
                        .anyMatch(message -> message.contains("请求签名验签已启用"));
            });
        } finally {
            logs.detach();
        }
    }

    /** 把某个类的 logger 上的日志抓到内存里（并临时把级别钉成 INFO，避免依赖外部 logback 配置） */
    private record LogCapture(Logger logger, Level previousLevel, ListAppender<ILoggingEvent> appender) {

        static LogCapture attach(Class<?> type) {
            Logger logger = (Logger) LoggerFactory.getLogger(type);
            Level previousLevel = logger.getLevel();
            logger.setLevel(Level.INFO);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            return new LogCapture(logger, previousLevel, appender);
        }

        java.util.List<String> messages() {
            return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        }

        void detach() {
            logger.detachAppender(appender);
            appender.stop();
            // 还原级别：surefire 默认同一个 JVM 跑完整个模块的测试，别影响其它用例
            logger.setLevel(previousLevel);
        }
    }
}
