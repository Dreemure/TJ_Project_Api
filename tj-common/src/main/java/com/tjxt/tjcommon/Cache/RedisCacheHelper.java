package com.tjxt.tjcommon.Cache;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.TypeReference;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import com.tjxt.tjcommon.Security.FieldEncryptionProperties;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.zip.CRC32;

/**
 * Redis JSON 缓存组件，统一处理空值墓碑、TTL 抖动和分布式重建锁。
 *
 * <p>Redis 访问异常按缓存未命中处理，调用方仍会执行数据库或远程查询，
 * 避免缓存故障直接打断只读业务；业务查询自身抛出的异常不会被缓存。</p>
 */
@Slf4j
public class RedisCacheHelper {

    private static final String VALUE_FIELD = "value";
    private static final String TOMBSTONE_FIELD = "tombstone";
    private static final String ENCRYPTED_CACHE_PREFIX = "TJENC1:";
    private static final long POLL_INTERVAL_MILLIS = 25L;

    private final StringRedisTemplate redisTemplate;
    private final RedissonClient redissonClient;
    private final CacheProperties properties;
    private final FieldEncryptionProperties encryptionProperties;
    private final SensitiveFieldCrypto fieldCrypto;
    private final Counter hitCounter;
    private final Counter missCounter;
    private final Counter tombstoneHitCounter;
    private final Counter loadCounter;
    private final Counter fallbackCounter;
    private final Counter errorCounter;

    public RedisCacheHelper(
            StringRedisTemplate redisTemplate,
            RedissonClient redissonClient,
            CacheProperties properties,
            MeterRegistry meterRegistry) {
        this(redisTemplate, redissonClient, properties,
                new FieldEncryptionProperties(), null, meterRegistry);
    }

    public RedisCacheHelper(
            StringRedisTemplate redisTemplate,
            RedissonClient redissonClient,
            CacheProperties properties,
            FieldEncryptionProperties encryptionProperties,
            SensitiveFieldCrypto fieldCrypto,
            MeterRegistry meterRegistry) {
        this.redisTemplate = redisTemplate;
        this.redissonClient = redissonClient;
        this.properties = properties;
        this.encryptionProperties = encryptionProperties;
        this.fieldCrypto = fieldCrypto;
        this.hitCounter = meterRegistry.counter("tj.cache.access", "result", "hit");
        this.missCounter = meterRegistry.counter("tj.cache.access", "result", "miss");
        this.tombstoneHitCounter = meterRegistry.counter("tj.cache.access", "result", "tombstone");
        this.loadCounter = meterRegistry.counter("tj.cache.load");
        this.fallbackCounter = meterRegistry.counter("tj.cache.fallback");
        this.errorCounter = meterRegistry.counter("tj.cache.error");
    }

    /**
     * 单 key 读穿缓存。
     *
     * @param logicalKey 不含全局前缀的业务 key
     * @param type       Fastjson2 反序列化类型
     * @param ttl        正常数据有效期；传 null 使用默认值
     * @param nullTtl    空值墓碑有效期；传 null 使用默认值，传 0 表示不缓存空值
     * @param loader     数据源查询方法，允许返回 null
     */
    public <T> T getOrLoad(
            String logicalKey,
            TypeReference<T> type,
            Duration ttl,
            Duration nullTtl,
            Supplier<T> loader) {
        if (!properties.isEnabled()) {
            return loader.get();
        }

        String key = physicalKey(logicalKey);
        CacheLookup<T> first = lookupPhysical(key, type);
        if (first.hit()) {
            recordHit(first);
            return first.value();
        }

        RLock lock;
        try {
            lock = rebuildLock(key);
        } catch (Exception e) {
            errorCounter.increment();
            fallbackCounter.increment();
            log.warn("Redis 重建锁创建失败，直接回源：key={}", key, e);
            return loader.get();
        }
        boolean acquired = false;
        try {
            CacheLookup<T> doubleChecked = lookupPhysical(key, type);
            if (doubleChecked.hit()) {
                recordHit(doubleChecked);
                return doubleChecked.value();
            }

            acquired = tryAcquire(lock);
            if (acquired) {
                CacheLookup<T> afterLock = lookupPhysical(key, type);
                if (afterLock.hit()) {
                    recordHit(afterLock);
                    return afterLock.value();
                }
                return loadAndStore(key, ttl, nullTtl, loader);
            }

            CacheLookup<T> waited = waitForRebuild(key, type);
            if (waited.hit()) {
                recordHit(waited);
                return waited.value();
            }
            fallbackCounter.increment();
            return loader.get();
        } finally {
            if (acquired) {
                unlockQuietly(lock);
            }
        }
    }

    /**
     * 按数字 ID 批量读穿缓存。
     *
     * <p>未命中的 ID 在同一把重建锁内交给调用方批量查询，既避免数据库 N+1，
     * 也会为不存在的 ID 写入短 TTL 的空值墓碑。</p>
     */
    public <T> List<T> getOrLoadBatch(
            Collection<Long> ids,
            Function<Long, String> keyFactory,
            TypeReference<T> type,
            Duration ttl,
            Duration nullTtl,
            Function<List<Long>, List<T>> loader,
            Function<T, Long> idExtractor) {
        List<Long> orderedIds = ids.stream()
                .filter(Objects::nonNull)
                .collect(Collectors.collectingAndThen(
                        Collectors.toCollection(LinkedHashSet::new),
                        ArrayList::new));
        if (orderedIds.isEmpty()) {
            return List.of();
        }
        if (!properties.isEnabled()) {
            return loader.apply(orderedIds);
        }

        Map<Long, String> idToKey = new LinkedHashMap<>();
        for (Long id : orderedIds) {
            idToKey.put(id, physicalKey(keyFactory.apply(id)));
        }

        Map<Long, T> values = new HashMap<>();
        Set<Long> missing = new LinkedHashSet<>();
        Map<Long, CacheLookup<T>> firstLookups = lookupMany(idToKey, type);
        for (Long id : orderedIds) {
            CacheLookup<T> lookup = firstLookups.get(id);
            if (lookup.hit()) {
                recordHit(lookup);
                if (lookup.value() != null) {
                    values.put(id, lookup.value());
                }
            } else {
                missing.add(id);
            }
        }
        if (missing.isEmpty()) {
            return orderedValues(orderedIds, values);
        }

        RLock lock;
        try {
            lock = batchRebuildLock(missing);
        } catch (Exception e) {
            errorCounter.increment();
            fallbackCounter.increment();
            log.warn("Redis 批量重建锁创建失败，直接回源：ids={}", missing, e);
            List<T> loaded = loader.apply(new ArrayList<>(missing));
            indexLoaded(loaded, idExtractor, values);
            return orderedValues(orderedIds, values);
        }
        boolean acquired = tryAcquire(lock);
        try {
            if (!acquired) {
                List<Long> unresolved = waitForBatchRebuild(
                        missing, idToKey, type, values);
                if (unresolved.isEmpty()) {
                    return orderedValues(orderedIds, values);
                }
                fallbackCounter.increment();
                List<T> loaded = loader.apply(unresolved);
                indexLoaded(loaded, idExtractor, values);
                return orderedValues(orderedIds, values);
            }

            Map<Long, String> missingKeys = new LinkedHashMap<>();
            missing.forEach(id -> missingKeys.put(id, idToKey.get(id)));
            Map<Long, CacheLookup<T>> secondLookups = lookupMany(missingKeys, type);
            List<Long> stillMissing = new ArrayList<>();
            for (Long id : missing) {
                CacheLookup<T> lookup = secondLookups.get(id);
                if (lookup.hit()) {
                    recordHit(lookup);
                    if (lookup.value() != null) {
                        values.put(id, lookup.value());
                    }
                } else {
                    stillMissing.add(id);
                }
            }
            if (stillMissing.isEmpty()) {
                return orderedValues(orderedIds, values);
            }

            List<T> loaded = loader.apply(stillMissing);
            loadCounter.increment();
            Map<Long, T> loadedById = indexLoaded(loaded, idExtractor, values);
            Duration positiveTtl = effectiveTtl(ttl, properties.getDefaultTtl());
            Duration negativeTtl = effectiveTtl(nullTtl, properties.getNullTtl());
            for (Long id : stillMissing) {
                T value = loadedById.get(id);
                store(physicalKey(keyFactory.apply(id)),
                        value == null ? negativeTtl : positiveTtl,
                        value);
            }
            return orderedValues(orderedIds, values);
        } finally {
            if (acquired) {
                unlockQuietly(lock);
            }
        }
    }

    /**
     * 批量抢锁失败时等待持锁实例重建。
     *
     * <p>等待期间已经出现的正常值或空值墓碑会被消费，只有超时后仍未解析的 ID
     * 才会交给调用方回源，避免热点批量请求同时击穿到数据库。</p>
     */
    private <T> List<Long> waitForBatchRebuild(
            Set<Long> missing,
            Map<Long, String> idToKey,
            TypeReference<T> type,
            Map<Long, T> values) {
        List<Long> unresolved = new ArrayList<>(missing);
        long deadline = System.nanoTime() + properties.getRebuildLockWait().toNanos();
        do {
            try {
                Thread.sleep(POLL_INTERVAL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            Map<Long, String> unresolvedKeys = new LinkedHashMap<>();
            for (Long id : unresolved) {
                unresolvedKeys.put(id, idToKey.get(id));
            }
            Map<Long, CacheLookup<T>> lookups = lookupMany(unresolvedKeys, type);
            List<Long> stillMissing = new ArrayList<>();
            for (Long id : unresolved) {
                CacheLookup<T> lookup = lookups.get(id);
                if (!lookup.hit()) {
                    stillMissing.add(id);
                    continue;
                }
                recordHit(lookup);
                if (lookup.value() != null) {
                    values.put(id, lookup.value());
                }
            }
            unresolved = stillMissing;
            if (unresolved.isEmpty()) {
                return unresolved;
            }
        } while (System.nanoTime() < deadline);
        return unresolved;
    }

    public <T> CacheLookup<T> lookup(String logicalKey, TypeReference<T> type) {
        return lookupPhysical(physicalKey(logicalKey), type);
    }

    public <T> void put(String logicalKey, T value, Duration ttl) {
        if (!properties.isEnabled()) {
            return;
        }
        store(physicalKey(logicalKey), effectiveTtl(ttl, properties.getDefaultTtl()), value);
    }

    public void putNull(String logicalKey, Duration nullTtl) {
        if (!properties.isEnabled()) {
            return;
        }
        store(physicalKey(logicalKey), effectiveTtl(nullTtl, properties.getNullTtl()), null);
    }

    public void evict(String logicalKey) {
        if (!properties.isEnabled()) {
            return;
        }
        try {
            redisTemplate.delete(physicalKey(logicalKey));
        } catch (Exception e) {
            errorCounter.increment();
            log.warn("Redis 缓存删除失败：key={}", logicalKey, e);
        }
    }

    /**
     * 事务提交后再删除缓存。
     * <p>这样回滚时不会误删仍然有效的旧缓存，也避免“先删缓存、后提交数据库”
     * 期间被其它请求重新加载成旧数据。</p>
     */
    public void evictAfterCommit(String logicalKey) {
        if (!properties.isEnabled()) {
            return;
        }
        runAfterCommit(() -> evict(logicalKey));
    }

    public void evictAllAfterCommit(Collection<String> logicalKeys) {
        if (!properties.isEnabled() || logicalKeys == null || logicalKeys.isEmpty()) {
            return;
        }
        List<String> copiedKeys = List.copyOf(logicalKeys);
        runAfterCommit(() -> evictAll(copiedKeys));
    }

    public void evictAll(Collection<String> logicalKeys) {
        if (!properties.isEnabled() || logicalKeys == null || logicalKeys.isEmpty()) {
            return;
        }
        try {
            redisTemplate.delete(logicalKeys.stream().map(this::physicalKey).toList());
        } catch (Exception e) {
            errorCounter.increment();
            log.warn("Redis 批量删除缓存失败：keys={}", logicalKeys, e);
        }
    }

    private <T> T loadAndStore(
            String key,
            Duration ttl,
            Duration nullTtl,
            Supplier<T> loader) {
        T value = loader.get();
        loadCounter.increment();
        Duration effective = effectiveTtl(value == null ? nullTtl : ttl,
                value == null ? properties.getNullTtl() : properties.getDefaultTtl());
        store(key, effective, value);
        return value;
    }

    private <T> CacheLookup<T> waitForRebuild(String key, TypeReference<T> type) {
        long deadline = System.nanoTime() + properties.getRebuildLockWait().toNanos();
        do {
            try {
                Thread.sleep(POLL_INTERVAL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return CacheLookup.miss();
            }
            CacheLookup<T> lookup = lookupPhysical(key, type);
            if (lookup.hit()) {
                return lookup;
            }
        } while (System.nanoTime() < deadline);
        return CacheLookup.miss();
    }

    private <T> Map<Long, CacheLookup<T>> lookupMany(
            Map<Long, String> idToKey,
            TypeReference<T> type) {
        List<String> keys = new ArrayList<>(idToKey.values());
        Map<Long, CacheLookup<T>> result = new HashMap<>();
        try {
            List<String> rawValues = redisTemplate.opsForValue().multiGet(keys);
            int index = 0;
            for (Map.Entry<Long, String> entry : idToKey.entrySet()) {
                String raw = rawValues == null || index >= rawValues.size()
                        ? null : rawValues.get(index++);
                CacheLookup<T> lookup = decode(entry.getValue(), raw, type);
                if (!lookup.hit()) {
                    missCounter.increment();
                }
                result.put(entry.getKey(), lookup);
            }
        } catch (Exception e) {
            errorCounter.increment();
            log.warn("Redis 批量读取失败，按未命中处理：keys={}", keys, e);
            missCounter.increment(keys.size());
            idToKey.keySet().forEach(id -> result.put(id, CacheLookup.miss()));
        }
        return result;
    }

    private <T> CacheLookup<T> lookupPhysical(String key, TypeReference<T> type) {
        try {
            String raw = redisTemplate.opsForValue().get(key);
            CacheLookup<T> lookup = decode(key, raw, type);
            if (!lookup.hit()) {
                missCounter.increment();
            }
            return lookup;
        } catch (Exception e) {
            errorCounter.increment();
            log.warn("Redis 读取失败，按未命中处理：key={}", key, e);
            missCounter.increment();
            return CacheLookup.miss();
        }
    }

    private <T> CacheLookup<T> decode(String key, String raw, TypeReference<T> type) {
        if (raw == null) {
            return CacheLookup.miss();
        }
        try {
            String payload = raw;
            if (encryptionProperties.isEnabled()) {
                if (!raw.startsWith(ENCRYPTED_CACHE_PREFIX) || fieldCrypto == null) {
                    throw new IllegalStateException("加密缓存环境读到非加密缓存值");
                }
                payload = fieldCrypto.decrypt(raw.substring(ENCRYPTED_CACHE_PREFIX.length()));
            } else if (raw.startsWith(ENCRYPTED_CACHE_PREFIX)) {
                throw new IllegalStateException("当前未启用字段加密，无法读取加密缓存");
            }
            JSONObject envelope = JSON.parseObject(payload);
            if (envelope.getBooleanValue(TOMBSTONE_FIELD)) {
                return CacheLookup.tombstone();
            }
            return CacheLookup.hit(envelope.getObject(VALUE_FIELD, type));
        } catch (Exception e) {
            errorCounter.increment();
            log.warn("缓存内容格式非法，删除异常 key={}", key, e);
            evictPhysical(key);
            return CacheLookup.miss();
        }
    }

    private void store(String physicalKey, Duration ttl, Object value) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        try {
            JSONObject envelope = new JSONObject();
            envelope.put(TOMBSTONE_FIELD, value == null);
            envelope.put(VALUE_FIELD, value);
            String payload = envelope.toJSONString();
            if (encryptionProperties.isEnabled()) {
                if (fieldCrypto == null) {
                    throw new IllegalStateException("缓存加密已启用但加密组件为空");
                }
                payload = ENCRYPTED_CACHE_PREFIX + fieldCrypto.encrypt(payload);
            }
            redisTemplate.opsForValue().set(
                    physicalKey,
                    payload,
                    ttl);
        } catch (Exception e) {
            errorCounter.increment();
            log.warn("Redis 缓存写入失败：key={}", physicalKey, e);
        }
    }

    private void evictPhysical(String physicalKey) {
        try {
            redisTemplate.delete(physicalKey);
        } catch (Exception e) {
            errorCounter.increment();
            log.warn("Redis 异常缓存清理失败：key={}", physicalKey, e);
        }
    }

    private <T> void recordHit(CacheLookup<T> lookup) {
        if (lookup.value() == null) {
            tombstoneHitCounter.increment();
        } else {
            hitCounter.increment();
        }
    }

    private <T> Map<Long, T> indexLoaded(
            List<T> loaded,
            Function<T, Long> idExtractor,
            Map<Long, T> destination) {
        Map<Long, T> indexed = new HashMap<>();
        if (loaded == null) {
            return indexed;
        }
        for (T value : loaded) {
            if (value == null) {
                continue;
            }
            Long id = idExtractor.apply(value);
            if (id != null) {
                indexed.put(id, value);
                destination.put(id, value);
            }
        }
        return indexed;
    }

    private <T> List<T> orderedValues(List<Long> ids, Map<Long, T> values) {
        return ids.stream()
                .map(values::get)
                .filter(Objects::nonNull)
                .toList();
    }

    private Duration effectiveTtl(Duration requested, Duration fallback) {
        Duration base = requested == null ? fallback : requested;
        if (base == null || base.isZero() || base.isNegative()) {
            return Duration.ZERO;
        }
        long baseMillis = base.toMillis();
        double jitter = properties.getTtlJitterRatio();
        long delta = (long) (baseMillis * jitter);
        long actual = delta <= 0
                ? baseMillis
                : ThreadLocalRandom.current().nextLong(-delta, delta + 1) + baseMillis;
        return Duration.ofMillis(Math.max(1, actual));
    }

    private String physicalKey(String logicalKey) {
        return properties.getKeyPrefix() + logicalKey;
    }

    private RLock rebuildLock(String physicalKey) {
        return redissonClient.getLock("lock:" + physicalKey + ":rebuild");
    }

    private RLock batchRebuildLock(Collection<Long> ids) {
        CRC32 crc = new CRC32();
        ids.stream()
                .sorted()
                .map(String::valueOf)
                .forEach(id -> crc.update(id.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        return redissonClient.getLock(
                "lock:" + properties.getKeyPrefix() + "batch:" + Long.toUnsignedString(crc.getValue(), 36));
    }

    private boolean tryAcquire(RLock lock) {
        try {
            return lock.tryLock(
                    properties.getRebuildLockWait().toMillis(),
                    properties.getRebuildLockLease().toMillis(),
                    TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fallbackCounter.increment();
            return false;
        } catch (Exception e) {
            errorCounter.increment();
            log.warn("Redis 缓存重建锁失败，直接回源：key={}",
                    lock.getName(), e);
            fallbackCounter.increment();
            return false;
        }
    }

    private void unlockQuietly(RLock lock) {
        try {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        } catch (Exception e) {
            log.warn("Redis 缓存重建锁释放失败：{}", lock.getName(), e);
        }
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            action.run();
                        }
                    });
            return;
        }
        action.run();
    }
}
