package com.tjxt.tjremark.Constants;

import com.tjxt.tjmicroservice.Constants.LikeBizType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link LikeBizType} 的契约单测（纯常量断言，不依赖任何中间件）。
 *
 * <p>为什么要测"几个字符串常量"：这些字面值是<b>跨端契约</b> ——
 * 前端 {@code src/api/classDetails.ts} 的 {@code LIKE_BIZ_TYPE}、tj-remark 的 Redis key、
 * tj-learning 的查询入参都按它拼接。改错大小写或改个名字<b>不会编译失败</b>，
 * 只会静默地"写进去、查不到"（点赞数与点赞态全变 0/不亮）。所以这里把字面值写死。</p>
 *
 * <p>放在 tj-remark 的测试里而不是 SDK 里：本模块是该契约最主要的消费方
 * （拼 Redis key 全靠它），测试跟消费方一起跑更能保证"改了 SDK 常量立刻红"。</p>
 */
class LikeBizTypeContractTest {

    @Test
    @DisplayName("字面值契约：QA / NOTE / COURSE 的值与大小写都不能变")
    void literalValues() {
        assertEquals("QA", LikeBizType.QA, "前端 LIKE_BIZ_TYPE.QA 必须与它逐字一致");
        assertEquals("NOTE", LikeBizType.NOTE, "前端 LIKE_BIZ_TYPE.NOTE 必须与它逐字一致");
        assertEquals("COURSE", LikeBizType.COURSE, "收藏侧 CollectRecordServiceImpl 用它当默认类型");
    }

    @Test
    @DisplayName("NOTIFIABLE 只含 QA：只有它有 MQ 消费端（写/取范围以此为准）")
    void notifiableContainsOnlyQa() {
        assertEquals(List.of("QA"), LikeBizType.NOTIFIABLE,
                "NOTIFIABLE 是待通知队列的写入与取用范围，当前只允许 QA");
        assertTrue(LikeBizType.NOTIFIABLE.contains(LikeBizType.QA));
        assertFalse(LikeBizType.NOTIFIABLE.contains(LikeBizType.NOTE),
                "NOTE 没有消费端：放进 NOTIFIABLE 会让它借 QA 的 routingKey 空跑，ZSet 无界增长");
        assertFalse(LikeBizType.NOTIFIABLE.contains(LikeBizType.COURSE),
                "COURSE 只用于收藏，既无点赞入口也无消费端");
    }

    @Test
    @DisplayName("ALL 是取值全集：QA / NOTE / COURSE 都在，与 NOTIFIABLE 是两个概念")
    void allIsTheFullSet() {
        assertTrue(LikeBizType.ALL.containsAll(List.of(LikeBizType.QA, LikeBizType.NOTE, LikeBizType.COURSE)),
                "ALL 表示「全部合法 bizType」，必须包含只用于收藏的 COURSE");
        assertEquals(3, LikeBizType.ALL.size(), "ALL 当前有且只有三个合法取值");
        assertEquals(1, LikeBizType.NOTIFIABLE.size(), "NOTIFIABLE 当前只有 QA 一个");
        assertTrue(LikeBizType.ALL.size() > LikeBizType.NOTIFIABLE.size(),
                "ALL != NOTIFIABLE：前者是取值合法性，后者是「有消费端、需要通知」");
    }

    @Test
    @DisplayName("不可变集合的坑：contains(null) 抛 NPE，调用方必须先判空")
    void containsNullThrows() {
        // 这不是要"测试 JDK 行为"，而是把一个真实踩点固化成文档：
        // List.of(...) 是不可变集合，contains(null) 会抛 NPE。
        // 因此 addLikeRecord 里必须先判 bizType == null 再 contains（顺序不能反）。
        assertThrows(NullPointerException.class, () -> LikeBizType.NOTIFIABLE.contains(null));
        assertThrows(NullPointerException.class, () -> LikeBizType.ALL.contains(null));
    }
}
