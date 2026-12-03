package com.tjxt.tjaigc.Support;

import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.function.Consumer;
import java.util.regex.Pattern;

/** 本地敏感信息脱敏与可配置词表。 */
@Component
@Slf4j
@RequiredArgsConstructor
public class AiContentGuard {
    private static final Pattern PRIVATE_VALUE = Pattern.compile(
            "(?i)[A-Z0-9._%+-]{1,64}@[A-Z0-9.-]{1,180}\\.[A-Z]{2,24}"
            + "|(?<![0-9])(?:[1-9][0-9]{16}[0-9X]|1[3-9][0-9]{9})(?![0-9])"
            + "|(?:sk-|Bearer )[A-Z0-9._-]{8,}");
    private static final Pattern TRAILING_TOKEN = Pattern.compile("(?i)(?:Bearer )?[A-Za-z0-9._%+@-]+$");

    private final AiProperties properties;

    /**
     * 检查发给模型前的输入内容。
     *
     * @param text 待处理的输入文本
     * @return 生成或查询得到的输入文本
     */
    public String input(String text) {
        if (properties.getBlockedPhrases().stream().anyMatch(phrase -> !phrase.isBlank() && text.contains(phrase))) {
            log.info("AI 内容规则阻止输入，userId={}", CurrentUser.id());
            throw new BadRequestException("输入包含不允许提交的内容");
        }
        return clean(text);
    }

    /**
     * 清理AI内容检查器。
     *
     * @param text 待处理的输入文本
     * @return 生成或查询得到的AI内容检查器文本
     */
    public String clean(String text) {
        String value = PRIVATE_VALUE.matcher(text).replaceAll("[已隐藏]");
        for (String phrase : properties.getBlockedPhrases()) {
            if (!phrase.isBlank()) value = value.replace(phrase, "[已隐藏]");
        }
        if (!value.equals(text)) log.info("AI 内容规则已隐藏敏感信息，userId={}", CurrentUser.id());
        return value;
    }

    /**
     * 创建用于检查流式输出片段的处理器。
     *
     * @param sink 接收流式内容检查结果的回调
     * @return 流式
     */
    public Stream stream(Consumer<String> sink) {
        return new Stream(sink);
    }

    /**
     * 保存单次流式内容检查的上下文。
     */
    public final class Stream {
        private final Consumer<String> sink;
        private final StringBuilder pending = new StringBuilder();

        private Stream(Consumer<String> sink) {
            this.sink = sink;
        }

        /**
         * 处理流式片段并返回可继续发送的内容。
         *
         * @param part 模型本次生成的文本片段
         */
        public void append(String part) {
            pending.append(part);
            // 暂存可能跨越下一片段的词或号码，再清理已确定完整的片段。
            int end = pending.length();
            var token = TRAILING_TOKEN.matcher(pending);
            if (token.find()) end = token.start();
            String value = pending.toString();
            if (value.length() >= 7 && value.regionMatches(true, value.length() - 7, "Bearer ", 0, 7)) {
                end = Math.min(end, pending.length() - 7);
            }
            for (String phrase : properties.getBlockedPhrases()) {
                int max = Math.min(phrase.length() - 1, pending.length());
                for (int length = max; length > 0; length--) {
                    if (phrase.startsWith(pending.substring(pending.length() - length))) {
                        end = Math.min(end, pending.length() - length);
                        break;
                    }
                }
                if (phrase.isBlank()) continue;
                int match = value.lastIndexOf(phrase, end);
                if (match >= 0 && match < end && match + phrase.length() > end) end = match;
            }
            emit(end);
        }

        /**
         * 结束流式内容检查并返回剩余输出。
         */
        public void finish() {
            String value = clean(pending.toString());
            pending.setLength(0);
            if (!value.isEmpty()) sink.accept(value);
        }

        private void emit(int end) {
            if (end == 0) return;
            String ready = clean(pending.substring(0, end));
            pending.delete(0, end);
            sink.accept(ready);
        }
    }
}
