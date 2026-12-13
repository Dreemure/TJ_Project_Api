-- =============================================================================
-- V3：user_coupon 领取幂等唯一键（2026-12-13）—— tj_promotion
-- =============================================================================
-- 背景：outbox 是至少一次投递（relay 已把事件发到 MQ，但没来得及把
--       outbox_event.status 改成 1 时，下一轮会重发），coupon.receive 因此可能被消费两次。
--       user_coupon 原先没有业务唯一键，重复投递会给同一用户插两张券，并把
--       coupon.issue_num 多加一次。
-- 作用：给 (user_id, coupon_id) 建唯一键。消费端 INSERT 命中唯一键时按"已发过"处理，
--       不再重复发券、不再加 issue_num。
-- 约束：
--   1. MySQL 8 没有 CREATE INDEX IF NOT EXISTS，这里先查 information_schema.STATISTICS，
--      再用 PREPARE/EXECUTE 条件执行 DDL；脚本可重复执行。
--   2. 新库（V1 已含该索引）执行时是 no-op；旧库（V1+V2 已应用、索引缺失）执行时才真正 ADD。
--   3. 判断条件是"存在列集合恰好为 (user_id, coupon_id) 的唯一索引"，不只看索引名：
--      旧库若已被人工用别的索引名修过，也不会重复建索引。
--   4. 如果旧库里已经存在重复的 (user_id, coupon_id) 记录，ADD UNIQUE KEY 会因
--      "Duplicate entry" 失败——这是有意的：不隐式删除用户券。先人工合并重复数据
--      （优先保留已使用/最早的一张），再重跑本脚本。排查 SQL：
--        SELECT user_id, coupon_id, COUNT(*) FROM tj_promotion.user_coupon
--        GROUP BY user_id, coupon_id HAVING COUNT(*) > 1;
-- =============================================================================
USE `tj_promotion`;

SET @has_uk := (
    SELECT COUNT(*)
    FROM (
        SELECT INDEX_NAME
        FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = 'tj_promotion'
          AND TABLE_NAME = 'user_coupon'
          AND NON_UNIQUE = 0
        GROUP BY INDEX_NAME
        HAVING COUNT(*) = 2
           AND SUM(COLUMN_NAME = 'user_id') = 1
           AND SUM(COLUMN_NAME = 'coupon_id') = 1
    ) AS uk
);

SET @ddl := IF(@has_uk = 0,
    'ALTER TABLE `tj_promotion`.`user_coupon` ADD UNIQUE KEY `uk_user_coupon_user_coupon` (`user_id`, `coupon_id`) USING BTREE',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
