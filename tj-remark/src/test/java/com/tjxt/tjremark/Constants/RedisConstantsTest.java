package com.tjxt.tjremark.Constants;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 点赞 Redis key 构造的纯逻辑单测（不依赖 Redis，{@code mvn test} 可跑）。
 *
 * <p>为什么要专门钉住拼 key 这个"看起来只是字符串拼接"的方法：
 * 点赞集合的写入（SADD/SREM）、点赞态查询（SISMEMBER）、点赞数查询（SCARD）三条路径
 * 共用 {@link RedisConstants#bizLikedKey}，任何一处格式漂移（少一个冒号、丢了 bizType）
 * 都不会报错，只会静默地"写进去 3 个、查出来 0 个"。这里的断言把字面值写死，
 * 改前缀/改结构必须同步改测试，改不动就说明有存量 key 会失配。</p>
 */
class RedisConstantsTest {

    @Test
    @DisplayName("bizLikedKey 拼出的就是 likes:set:biz:type:{bizType}:{bizId}")
    void bizLikedKeyFormat() {
        assertEquals("likes:set:biz:type:QA:123",
                RedisConstants.bizLikedKey("QA", 123L),
                "点赞集合 key 的格式是与读写两侧共用的契约，不能变");
        assertEquals("likes:set:biz:type:NOTE:456",
                RedisConstants.bizLikedKey("NOTE", 456L));
        assertEquals("likes:set:biz:type:COURSE:1",
                RedisConstants.bizLikedKey("COURSE", 1L),
                "COURSE 也走同一个拼法（收藏侧引用了同一个常量）");
    }

    @Test
    @DisplayName("不同类型的同号 id 必须得到不同的 key（这正是当初的 bug）")
    void sameIdDifferentTypeGivesDifferentKey() {
        String qa = RedisConstants.bizLikedKey("QA", 5L);
        String note = RedisConstants.bizLikedKey("NOTE", 5L);
        String course = RedisConstants.bizLikedKey("COURSE", 5L);

        assertNotEquals(qa, note,
                "QA 的 5 与 NOTE 的 5 必须落在两个集合：否则「我点过赞吗」会误判");
        assertNotEquals(qa, course);
        assertNotEquals(note, course);
        // 三者都含各自的类型段，而不是靠 id 区分
        assertTrue(qa.contains(":QA:"), "key 里必须有类型段");
        assertTrue(note.contains(":NOTE:"), "key 里必须有类型段");
    }

    @Test
    @DisplayName("前缀常量字面值：点赞集合 / 待通知队列两个 key 前缀都不得漂移")
    void keyPrefixLiterals() {
        assertEquals("likes:set:biz:type:", RedisConstants.LIKES_BIZ_TYPE_KEY_PREFIX,
                "点赞集合前缀：与读写查询三条路径共用");
        assertEquals("likes:times:type:", RedisConstants.LIKES_TIMES_KEY_PREFIX,
                "待通知增量队列前缀：只有 LikeBizType.NOTIFIABLE 的类型会写它");
        // 队列 key 由「前缀 + bizType」拼出（见 readLikedTimesAndSendMessage / addLikeRecord）
        assertEquals("likes:times:type:QA",
                RedisConstants.LIKES_TIMES_KEY_PREFIX + "QA",
                "QA 的待通知队列 key（唯一有消费端的类型）");
    }

    @Test
    @DisplayName("bizId 为 null 时拼出 ...:null 的怪 key：所以调用方必须先跳过 null")
    void nullBizIdProducesJunkKey() {
        // 锁定既有行为：本方法只如实拼接、不做判空。
        // 正因如此，读取路径（isBizLiked / getLikedTimes）都要先跳过 null 再拼 key，
        // 否则会拼出 likes:set:biz:type:QA:null —— 一个既查不到又白占管道位的 key。
        assertEquals("likes:set:biz:type:QA:null",
                RedisConstants.bizLikedKey("QA", null),
                "null id 会拼成 :null，这是调用方需要判空的依据");
    }
}
