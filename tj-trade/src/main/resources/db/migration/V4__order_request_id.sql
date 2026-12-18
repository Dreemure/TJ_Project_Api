-- ============================================================================
-- V4：order.request_id —— 下单 HTTP 接口的幂等键（2026-12-18）—— tj-trade
-- ============================================================================
-- 背景：V1__baseline.sql 已冻结，执行过 V1 的旧库不会重跑 V1；本迁移把
--       「下单请求号」的结构增量补到已发布库。新库（已执行最新 V1）执行时全部为 no-op。
-- 作用：
--   1) order 增加 request_id：客户端为「一次下单意图」生成的请求号（Protal 结算页生成，
--      同一次下单的重试 / 刷新后重提都传同一个值）；
--   2) 唯一索引 uk_order_user_request (user_id, request_id)：同一用户同一个请求号
--      只能落一张订单，是并发重复提交时的最后防线（应用层先查后返只是快路径）。
-- 约束：
--   * 可重复执行（第二次全部为 no-op）；只改结构、不动数据；
--   * 存量订单与不带请求号的请求 request_id 为 NULL —— MySQL 唯一索引允许多个 NULL；
--   * 逻辑删除的订单仍占用 (user_id, request_id)：同一个请求号按幂等语义返回原订单，
--     不会重新落库（客户端在下单成功后即清掉请求号，下一次下单会拿到新号）。
-- ============================================================================
USE `tj_trade`;

-- ----------------------------------------------------------------------------
-- 1. order.request_id：下单请求号（客户端幂等键）
-- ----------------------------------------------------------------------------
SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = 'tj_trade' AND TABLE_NAME = 'order' AND COLUMN_NAME = 'request_id') = 0,
    'ALTER TABLE `tj_trade`.`order` ADD COLUMN `request_id` varchar(64) DEFAULT NULL COMMENT ''下单请求号（客户端幂等键；同一次下单的重试传同一个值）'' AFTER `coupon_ids`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ----------------------------------------------------------------------------
-- 2. uk_order_user_request (user_id, request_id)：同一用户同一请求号只能落一单
-- ----------------------------------------------------------------------------
SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = 'tj_trade' AND TABLE_NAME = 'order' AND INDEX_NAME = 'uk_order_user_request') = 0,
    'ALTER TABLE `tj_trade`.`order` ADD UNIQUE KEY `uk_order_user_request` (`user_id`, `request_id`)',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;
