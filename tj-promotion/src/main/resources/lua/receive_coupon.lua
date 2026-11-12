-- 领券脚本：原子校验「活动是否开始/库存/是否结束/每人限领」，全部通过才扣库存
-- KEYS[1] = prs:coupon:{couponId}        优惠券缓存（Hash：issueBeginTime/issueEndTime/totalNum/userLimit）
-- KEYS[2] = prs:user:coupon:{couponId}   用户领券次数（Hash：field=userId，value=次数）
-- ARGV[1] = userId
-- 返回：1=活动未开始(缓存不存在) 2=库存不足 3=活动已结束 4=领取次数过多 0=成功
--
-- 【时间单位】issueBeginTime/issueEndTime 由 Java 侧（CouponServiceImpl#cacheCouponInfo）
-- 用 DateUtils.toEpochMilli 写入，单位是【毫秒】；而 redis.call('time') 返回 [秒, 微秒]，
-- 所以这里必须换算成毫秒再比较。老项目直接拿 time()[1]（秒）去比毫秒，
-- "now(秒) > issueEndTime(毫秒)" 永远不成立 → "活动已经结束" 这一支形同虚设。
--
-- 【哨兵值 / null 兜底】coupon 表的 issue_begin_time/issue_end_time/total_num/user_limit 都允许 NULL
-- （db/schema.sql 第 2762~2771 行）。Java 侧 CouponServiceImpl#couponCacheMap 统一写哨兵值，
-- 这里必须按同一口径解析：老项目会写出字符串 "null"，tonumber("null") 得 nil，
-- nil 参与比较会让整个脚本报错、领券接口 500。约定：
--   totalNum     = -1 → 总量不限（跳过库存判断，也不做扣减）
--   issueEndTime = 0（或负数/字段缺失）→ 不限制结束时间（跳过"活动已结束"判断）
--   userLimit    = -1 → 不限领（用户领券次数照旧累加，只跳过次数判断）
-- 任何取值都不再让 nil 参与比较。
if(redis.call('exists', KEYS[1]) == 0) then
    return 1
end
-- totalNum：-1 = 总量不限；缺失/非法（老缓存的 "null"）同样按 -1 处理
local totalNum = tonumber(redis.call('hget', KEYS[1], 'totalNum')) or -1
if(totalNum ~= -1 and totalNum <= 0) then
    return 2
end
local t = redis.call('time')
local nowMs = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
-- issueEndTime：0 = 不限制结束时间；缺失/非法按 0 处理
local endMs = tonumber(redis.call('hget', KEYS[1], 'issueEndTime')) or 0
if(endMs > 0 and nowMs > endMs) then
    return 3
end
-- userLimit：-1 = 不限领；缺失/非法按 -1 处理。
-- 注意：用户领券次数是【无条件累加】的（与改动前一致，hincrby 单独一行而不是塞进比较表达式），
-- 否则 Lua 的 and 短路会让"不限领"时漏掉累加。
local userLimit = tonumber(redis.call('hget', KEYS[1], 'userLimit')) or -1
local issued = redis.call('hincrby', KEYS[2], ARGV[1], 1)
if(userLimit ~= -1 and userLimit < issued) then
    return 4
end
-- 总量不限（-1）时不做扣减，避免哨兵值被 hincrby 越减越负
if(totalNum ~= -1) then
    redis.call('hincrby', KEYS[1], "totalNum", "-1")
end
return 0
