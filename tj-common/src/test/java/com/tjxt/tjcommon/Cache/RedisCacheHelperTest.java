package com.tjxt.tjcommon.Cache;

import com.alibaba.fastjson2.TypeReference;
import com.tjxt.tjcommon.Security.FieldEncryptionProperties;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
class RedisCacheHelperTest {

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private RedissonClient redissonClient;
    private RLock lock;
    private CacheProperties properties;
    private RedisCacheHelper cacheHelper;

    @BeforeEach
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        redissonClient = mock(RedissonClient.class);
        lock = mock(RLock.class);
        properties = new CacheProperties();
        properties.setRebuildLockWait(Duration.ofMillis(20));
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redissonClient.getLock(anyString())).thenReturn(lock);
        cacheHelper = new RedisCacheHelper(
                redisTemplate, redissonClient, properties, new SimpleMeterRegistry());
    }

    @Test
    @DisplayName("正常缓存命中后不再调用数据源")
    void cacheHitDoesNotInvokeLoader() {
        String raw = "{\"tombstone\":false,\"value\":\"cached-value\"}";
        when(valueOperations.get("tj:cache:v1:test:1")).thenReturn(raw);

        AtomicInteger loads = new AtomicInteger();
        String value = cacheHelper.getOrLoad(
                "test:1",
                new TypeReference<String>() {
                },
                Duration.ofMinutes(1),
                Duration.ofSeconds(10),
                () -> {
                    loads.incrementAndGet();
                    return "source-value";
                });

        assertEquals("cached-value", value);
        assertEquals(0, loads.get());
    }

    @Test
    @DisplayName("空值墓碑命中后直接返回 null，避免缓存穿透")
    void tombstonePreventsCachePenetration() {
        String raw = "{\"tombstone\":true,\"value\":null}";
        when(valueOperations.get("tj:cache:v1:test:2")).thenReturn(raw);

        AtomicInteger loads = new AtomicInteger();
        String value = cacheHelper.getOrLoad(
                "test:2",
                new TypeReference<String>() {
                },
                Duration.ofMinutes(1),
                Duration.ofSeconds(10),
                () -> {
                    loads.incrementAndGet();
                    return null;
                });

        assertNull(value);
        assertEquals(0, loads.get());
        verify(valueOperations, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("拿到重建锁后只查一次数据源并写入带抖动的 TTL")
    void rebuildLoadsOnceAndWritesJitteredTtl() throws Exception {
        when(valueOperations.get("tj:cache:v1:test:3")).thenReturn(null);
        when(lock.tryLock(20L, 10_000L, TimeUnit.MILLISECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        AtomicInteger loads = new AtomicInteger();
        String value = cacheHelper.getOrLoad(
                "test:3",
                new TypeReference<String>() {
                },
                Duration.ofMinutes(10),
                Duration.ofSeconds(10),
                () -> {
                    loads.incrementAndGet();
                    return "source-value";
                });

        assertEquals("source-value", value);
        assertEquals(1, loads.get());
        ArgumentCaptor<Duration> ttlCaptor = ArgumentCaptor.forClass(Duration.class);
        verify(valueOperations).set(
                eq("tj:cache:v1:test:3"),
                eq("{\"tombstone\":false,\"value\":\"source-value\"}"),
                ttlCaptor.capture());
        long seconds = ttlCaptor.getValue().toSeconds();
        assertTrue(seconds >= 8 * 60 && seconds <= 12 * 60);
        verify(lock).unlock();
    }

    @Test
    @DisplayName("重建锁不可用时数据源异常只抛出一次，不重复执行")
    void loaderExceptionIsNotRetriedAsCacheFailure() throws Exception {
        when(valueOperations.get("tj:cache:v1:test:4")).thenReturn(null);
        when(lock.tryLock(20L, 10_000L, TimeUnit.MILLISECONDS)).thenReturn(false);

        AtomicInteger loads = new AtomicInteger();
        IllegalStateException error = assertThrows(IllegalStateException.class, () ->
                cacheHelper.getOrLoad(
                        "test:4",
                        new TypeReference<String>() {
                        },
                        Duration.ofMinutes(1),
                        Duration.ofSeconds(10),
                        () -> {
                            loads.incrementAndGet();
                            throw new IllegalStateException("数据源失败");
                        }));

        assertEquals("数据源失败", error.getMessage());
        assertEquals(1, loads.get());
    }

    @Test
    @DisplayName("批量读取同时识别正常值、空值墓碑和缺失 ID")
    void batchLookupUsesTombstonesAndLoadsOnlyMissingIds() throws Exception {
        when(valueOperations.multiGet(anyList())).thenReturn(
                java.util.Arrays.asList(
                        "{\"tombstone\":false,\"value\":{\"id\":1,\"name\":\"一\"}}",
                        "{\"tombstone\":true,\"value\":null}",
                        null),
                java.util.Arrays.asList((String) null));
        when(lock.tryLock(20L, 10_000L, TimeUnit.MILLISECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        List<TestValue> values = cacheHelper.getOrLoadBatch(
                List.of(1L, 2L, 3L),
                id -> "batch:" + id,
                new TypeReference<TestValue>() {
                },
                Duration.ofMinutes(1),
                Duration.ofSeconds(10),
                missingIds -> missingIds.stream()
                        .map(id -> new TestValue(id, "缺失后回源"))
                        .toList(),
                TestValue::id);

        assertEquals(List.of(1L, 3L), values.stream().map(TestValue::id).collect(Collectors.toList()));
        assertEquals(2, values.size());
    }

    @Test
    @DisplayName("批量重建锁竞争时等待持锁实例写缓存，避免同时回源")
    void batchWaitsForAnotherInstanceInsteadOfLoadingImmediately() throws Exception {
        String rebuilt = "{\"tombstone\":false,\"value\":{\"id\":8,\"name\":\"重建结果\"}}";
        when(valueOperations.multiGet(anyList()))
                .thenReturn(java.util.Collections.singletonList((String) null))
                .thenReturn(java.util.Collections.singletonList(rebuilt));
        when(lock.tryLock(20L, 10_000L, TimeUnit.MILLISECONDS)).thenReturn(false);

        AtomicInteger loads = new AtomicInteger();
        List<TestValue> values = cacheHelper.getOrLoadBatch(
                List.of(8L),
                id -> "batch:wait:" + id,
                new TypeReference<TestValue>() {
                },
                Duration.ofMinutes(1),
                Duration.ofSeconds(10),
                missingIds -> {
                    loads.incrementAndGet();
                    return List.of(new TestValue(8L, "直接回源"));
                },
                TestValue::id);

        assertEquals(1, values.size());
        assertEquals("重建结果", values.getFirst().name());
        assertEquals(0, loads.get());
        verify(lock, never()).unlock();
    }

    @Test
    @DisplayName("启用字段加密后，Redis 缓存值不包含业务明文，且可再次解密读取")
    void encryptedCacheRoundTrip() throws Exception {
        FieldEncryptionProperties encryption = new FieldEncryptionProperties();
        encryption.setEnabled(true);
        encryption.setKey(key((byte) 7));
        encryption.setBlindIndexKey(key((byte) 8));
        SensitiveFieldCrypto crypto = new SensitiveFieldCrypto(encryption);
        RedisCacheHelper encryptedHelper = new RedisCacheHelper(
                redisTemplate, redissonClient, properties, encryption, crypto, new SimpleMeterRegistry());
        AtomicReference<String> stored = new AtomicReference<>();
        when(valueOperations.get("tj:cache:v1:secure:1"))
                .thenAnswer(ignored -> stored.get());
        org.mockito.Mockito.doAnswer(invocation -> {
            stored.set(invocation.getArgument(1));
            return null;
        }).when(valueOperations).set(eq("tj:cache:v1:secure:1"), anyString(), any(Duration.class));
        when(lock.tryLock(20L, 10_000L, TimeUnit.MILLISECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        String first = encryptedHelper.getOrLoad(
                "secure:1",
                new TypeReference<String>() {
                },
                Duration.ofMinutes(1),
                Duration.ofSeconds(10),
                () -> "13800138000");
        String raw = stored.get();
        String second = encryptedHelper.getOrLoad(
                "secure:1",
                new TypeReference<String>() {
                },
                Duration.ofMinutes(1),
                Duration.ofSeconds(10),
                () -> {
                    throw new AssertionError("第二次读取应命中加密缓存");
                });

        assertEquals("13800138000", first);
        assertEquals("13800138000", second);
        assertTrue(raw.startsWith("TJENC1:v1:"));
        assertFalse(raw.contains("13800138000"));
    }

    public record TestValue(Long id, String name) {
    }

    private static String key(byte value) {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, value);
        return Base64.getEncoder().encodeToString(key);
    }
}
