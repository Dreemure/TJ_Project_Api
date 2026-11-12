-- 兑换码兑换脚本：位图判重 + ZSet 反查券id + 券缓存校验时间与限领，全部通过才占用兑换码
-- KEYS[1] = coupon:code:map    已兑换位图（offset=序列号）
-- KEYS[2] = coupon:code:range  ZSet（member=couponId，score=该券兑换码的最大序列号）
-- ARGV[1] = serialNum
-- ARGV[2] = serialNum + 5000（向后找券的区间上界）
-- ARGV[3] = userId
-- 返回："1"=兑换码已兑换 "2"=无效兑换码 "3"=活动未开始 "4"=活动已结束 "5"=领取次数过多 或 券id(>=10)
--
-- 【时间单位】与 receive_coupon.lua 保持一致：缓存里的 issueEndTime 是 Java 侧写入的【毫秒】，
-- 而 redis.call('time') 返回 [秒, 微秒]，这里换算成毫秒再比较
-- （老项目拿秒比毫秒，"活动已经结束"这一支永远不会命中）。
--
-- 【哨兵值 / null 兜底】与 receive_coupon.lua 同一口径（见 CouponServiceImpl#couponCacheMap）：
--   issueEndTime = 0（或负数/字段缺失）→ 不限制结束时间，跳过"活动已结束"判断
--   userLimit    = -1 → 不限领，用户兑换次数照旧累加，只跳过次数判断
-- 老项目会把 NULL 字段写成字符串 "null"，tonumber("null") 得 nil，
-- nil 参与比较会让脚本报错、兑换接口 500；这里用 `or 哨兵值` 保证不会有 nil 参与比较。
if(redis.call('GETBIT', KEYS[1], ARGV[1]) == 1) then
    return "1"
end
local arr = redis.call('ZRANGEBYSCORE', KEYS[2], ARGV[1], ARGV[2], 'LIMIT', 0, 1);
if(#arr == 0) then
    return "2"
end
local cid = arr[1]
local _k1 = "prs:coupon:" .. cid
local _k2 = "prs:user:coupon:" .. cid
if(redis.call('EXISTS', _k1) == 0) then
    return "3"
end
local t = redis.call('time')
local nowMs = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
local endMs = tonumber(redis.call('HGET', _k1, 'issueEndTime')) or 0
if(endMs > 0 and nowMs > endMs) then
    return "4"
end
-- 用户兑换次数无条件累加（与改动前一致：hincrby 单独一行，不依赖 and 的短路）
local userLimit = tonumber(redis.call('HGET', _k1, 'userLimit')) or -1
local issued = redis.call('HINCRBY', _k2, ARGV[3], 1)
if(userLimit ~= -1 and userLimit < issued) then
    return "5"
end
redis.call('SETBIT', KEYS[1], ARGV[1], "1")
return cid
