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
 * 为业务查询提供 Redis 读缓存，统一处理 Key 前缀、序列化、过期时间和并发回填。
 *
 * <p>空值墓碑记录数据不存在，命中后可直接返回空值。Redis 读取失败按未命中处理，
 * 调用方提供的数据源查询仍可执行。数据源自己的异常会继续抛给调用方。</p>
 *
 * <p>关闭缓存时，带数据源回调的查询直接查源，缓存写入和失效操作跳过 Redis。</p>
 */
@Slf4j
public class RedisCacheHelper {

    /** 缓存 JSON 中存放业务值的字段名。 */
    private static final String VALUE_FIELD = "value";
    /** 缓存 JSON 中标记数据不存在的字段名，字段值为 {@code true} 时命中空值墓碑。 */
    private static final String TOMBSTONE_FIELD = "tombstone";
    /** 加密缓存值的格式前缀，后面接加密后的 JSON。 */
    private static final String ENCRYPTED_CACHE_PREFIX = "TJENC1:";
    /** 等待其他请求回填时，两次查询缓存之间的休眠间隔。 */
    private static final long POLL_INTERVAL_MILLIS = 25L;

    private final StringRedisTemplate redisTemplate;
    private final RedissonClient redissonClient;
    private final CacheProperties properties;
    private final FieldEncryptionProperties encryptionProperties;
    private final SensitiveFieldCrypto fieldCrypto;
    /** 返回普通缓存值的命中次数。 */
    private final Counter hitCounter;
    /** 缓存读取未命中次数。同一个请求在等待回填时可能重复读取。 */
    private final Counter missCounter;
    /** 命中空值墓碑并识别出数据不存在的次数。 */
    private final Counter tombstoneHitCounter;
    /** 在持锁回填路径上完成数据源查询的次数。 */
    private final Counter loadCounter;
    /** 锁失败、中断或等待回填后仍需查数据源等降级事件的次数。 */
    private final Counter fallbackCounter;
    /** 缓存读写、内容解码和重建锁等操作发生错误的次数。 */
    private final Counter errorCounter;

    /**
     * 创建使用普通 JSON 缓存值的组件。
     *
     * @param redisTemplate Redis 字符串读写入口
     * @param redissonClient 分布式重建锁客户端
     * @param properties 缓存开关、Key 前缀、有效期和锁策略
     * @param meterRegistry 缓存指标注册器
     */
    public RedisCacheHelper(
            StringRedisTemplate redisTemplate,
            RedissonClient redissonClient,
            CacheProperties properties,
            MeterRegistry meterRegistry) {
        this(redisTemplate, redissonClient, properties,
                new FieldEncryptionProperties(), null, meterRegistry);
    }

    /**
     * 创建可按字段加密配置保护缓存值的组件，并注册读写和回源指标。
     *
     * @param redisTemplate Redis 字符串读写入口
     * @param redissonClient 分布式重建锁客户端
     * @param properties 缓存开关、Key 前缀、有效期和锁策略
     * @param encryptionProperties 控制是否对缓存值加密
     * @param fieldCrypto 缓存值的加解密组件，关闭加密时可以为空
     * @param meterRegistry 缓存指标注册器
     */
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
     * 查询单个业务 Key。缓存未命中时调用数据源，并在拿到重建锁后回填结果。
     *
     * <p>拿不到锁时先等其他请求回填，仍未命中则直接查数据源。</p>
     *
     * @param logicalKey 不含全局前缀的业务 Key
     * @param type 缓存值的反序列化类型
     * @param ttl 正常值有效期，传 {@code null} 使用默认值，非正数时跳过回填
     * @param nullTtl 空值墓碑有效期，传 {@code null} 使用默认值，非正数时跳过回填
     * @param loader 数据源查询方法，返回 {@code null} 表示数据不存在
     * @param <T> 缓存值类型
     * @return 查到的业务值，数据不存在时返回 {@code null}
     * @throws RuntimeException 数据源查询抛出的运行时异常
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
     * 按 ID 批量查询缓存，把未查到的一组 ID 交给数据源批量查询。
     *
     * <p>先过滤空 ID 并去重。命中空值墓碑的 ID 当作数据不存在，持锁回填时也会为
     * 数据源未返回的 ID 写入空值墓碑。</p>
     *
     * @param ids 要查询的 ID 集合
     * @param keyFactory 根据 ID 生成不含全局前缀的业务 Key
     * @param type 缓存值的反序列化类型
     * @param ttl 正常值有效期，传 {@code null} 使用默认值，非正数时跳过回填
     * @param nullTtl 空值墓碑有效期，传 {@code null} 使用默认值，非正数时跳过回填
     * @param loader 按给定 ID 批量查询数据源，可省略不存在的结果
     * @param idExtractor 从查询结果提取 ID，用于匹配请求和组织返回顺序
     * @param <T> 缓存值类型
     * @return 按 ID 首次出现的顺序返回已找到的值
     * @throws RuntimeException 数据源查询或提取结果 ID 时抛出的运行时异常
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
            Map<Long, T> values = new HashMap<>();
            indexLoaded(loader.apply(orderedIds), idExtractor, values);
            return orderedValues(orderedIds, values);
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
     * 等待其他请求回填批量缓存，收集已找到的值并返回仍需查数据源的 ID。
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

    /**
     * 仅查询缓存。关闭读缓存时直接返回未命中。
     *
     * @param logicalKey 不含全局前缀的业务 Key
     * @param type 缓存值的反序列化类型
     * @param <T> 缓存值类型
     * @return 区分命中、空值墓碑和未命中的查询结果
     */
    public <T> CacheLookup<T> lookup(String logicalKey, TypeReference<T> type) {
        if (!properties.isEnabled()) {
            return CacheLookup.miss();
        }
        return lookupPhysical(physicalKey(logicalKey), type);
    }

    /**
     * 把调用方已取得的值写入缓存，并按配置调整有效期。
     *
     * @param logicalKey 不含全局前缀的业务 Key
     * @param value 要缓存的业务值，传 {@code null} 时写入空值墓碑
     * @param ttl 缓存有效期，传 {@code null} 使用普通值默认 TTL，非正数时跳过写入
     * @param <T> 缓存值类型
     */
    public <T> void put(String logicalKey, T value, Duration ttl) {
        if (!properties.isEnabled()) {
            return;
        }
        store(physicalKey(logicalKey), effectiveTtl(ttl, properties.getDefaultTtl()), value);
    }

    /**
     * 缓存数据不存在的结果，避免查询同一个不存在的 Key 时反复访问数据源。
     *
     * @param logicalKey 不含全局前缀的业务 Key
     * @param nullTtl 空值墓碑有效期，传 {@code null} 使用空值默认 TTL，非正数时跳过写入
     */
    public void putNull(String logicalKey, Duration nullTtl) {
        if (!properties.isEnabled()) {
            return;
        }
        store(physicalKey(logicalKey), effectiveTtl(nullTtl, properties.getNullTtl()), null);
    }

    /**
     * 立即删除一个缓存 Key。Redis 删除失败时记录日志和错误指标。
     *
     * @param logicalKey 不含全局前缀的业务 Key
     */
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
     * 在事务成功提交后删除一个缓存 Key。当前没有事务同步时立即删除。
     *
     * @param logicalKey 不含全局前缀的业务 Key
     */
    public void evictAfterCommit(String logicalKey) {
        if (!properties.isEnabled()) {
            return;
        }
        runAfterCommit(() -> evict(logicalKey));
    }

    /**
     * 在事务成功提交后批量删除缓存。当前没有事务同步时立即删除。
     *
     * @param logicalKeys 不含全局前缀且不含空元素的业务 Key 集合，空集合直接跳过
     * @throws NullPointerException 缓存开启且集合中包含 {@code null} 元素时
     */
    public void evictAllAfterCommit(Collection<String> logicalKeys) {
        if (!properties.isEnabled() || logicalKeys == null || logicalKeys.isEmpty()) {
            return;
        }
        List<String> copiedKeys = List.copyOf(logicalKeys);
        runAfterCommit(() -> evictAll(copiedKeys));
    }

    /**
     * 立即批量删除缓存 Key。Redis 删除失败时记录日志和错误指标。
     *
     * @param logicalKeys 不含全局前缀的业务 Key 集合，空集合直接跳过
     */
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

    /** 轮询其他请求的回填结果，等到超时或线程中断时按未命中处理。 */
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

    /** 按映射的遍历顺序发起一次批量读取，并按相同顺序把 Redis 返回值对应回 ID。 */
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

    /** 识别空值墓碑或解码业务值。无法解码时尝试清除异常缓存，并返回未命中。 */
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

    /** 写入带墓碑标记的 JSON，按需加密，并在同一次写入时设置有效期。 */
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

    /** 优先使用业务有效期，对正数有效期加随机抖动，返回零时调用方跳过写入。 */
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

    /** 用排序后的缺失 ID 生成锁名，同一组 ID 改变传入顺序时仍使用同一把锁。 */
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
