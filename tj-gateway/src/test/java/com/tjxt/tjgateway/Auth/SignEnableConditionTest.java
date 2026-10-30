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
 * {@code tj.sign.enabled} 开关的条件装配测试。
 *
 * <p>钉住两件事 —— 都属于"注释/日志写的是 A、实际行为是 B"这一类问题：</p>
 * <ol>
 *   <li>关闭时 {@link SignKeyResolver} 与 {@link RequestSignFilter} **都不创建**
 *       （两者的 {@code @ConditionalOnProperty} 条件必须一致：本类只被过滤器注入，
 *        条件不同才会出现"过滤器建了、解析器没建"的启动失败）；</li>
 *   <li>关闭时启动日志里**不再出现**"请求签名验签已启用"。</li>
 * </ol>
 *
 * <p>⚠️ 第 2 条必须配一个"开启时这行日志确实会出现"的用例。否则一旦 logger 名写错、
 * 或者日志级别把 INFO 关掉了，"断言没有这行日志"会**永远通过** —— 等于什么都没测。
 * 这是本项目在别处已经踩过的坑（"永远返回 true 的授权组件，所有用例都能过"）。</p>
 *
 * <p>只装配这三个类：不碰 Nacos、不连 Redis，也不需要把整个网关上下文拉起来。</p>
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
