-- ============================================================================
-- outbox 重试升级：指数退避重试 + 死信表（每个业务库各执行一份）
-- 适用：tj_pay、tj_trade、tj_promotion、tj_user
-- 前置：已执行 006_outbox.sql（或各服务 Flyway V1__baseline.sql）
-- 说明：
--   1. outbox_event 新增 attempts（失败次数）/ next_attempt_at（下次可投递时间）；
--      attempts 若缺则补齐，历史 retry_count 数据一次性回填；retry_count 列保留但
--      不再被代码读写（灰度回滚时仍可参考）。
--   2. outbox_dead_letter 与 outbox_event 同库：重试达到 6 次的事件复制到此表，
--      原表 status 置 2（0 待发布 / 1 已发布 / 2 已转死信）。
--   3. ALTER 通过 information_schema 判断列是否存在，脚本可重复执行。
-- ============================================================================

-- ---------------------------------------------------------------------------
-- 1. tj_pay
-- ---------------------------------------------------------------------------
SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = 'tj_pay' AND TABLE_NAME = 'outbox_event' AND COLUMN_NAME = 'attempts') = 0,
    'ALTER TABLE `tj_pay`.`outbox_event` ADD COLUMN `attempts` int NOT NULL DEFAULT ''0'' COMMENT ''发布失败次数'' AFTER `status`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = 'tj_pay' AND TABLE_NAME = 'outbox_event' AND COLUMN_NAME = 'next_attempt_at') = 0,
    'ALTER TABLE `tj_pay`.`outbox_event` ADD COLUMN `next_attempt_at` datetime DEFAULT NULL COMMENT ''下次可投递时间，NULL 表示立即可投'' AFTER `attempts`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 历史失败次数回填（新库无数据，等同于空操作）
UPDATE `tj_pay`.`outbox_event` SET `attempts` = `retry_count` WHERE `attempts` = 0 AND `retry_count` > 0;

CREATE TABLE IF NOT EXISTS `tj_pay`.`outbox_dead_letter` (
  `id`         bigint       NOT NULL COMMENT '原 outbox_event.id',
  `trade_no`   varchar(64)  NOT NULL COMMENT '业务单号（原 aggregate_id）',
  `event_type` varchar(64)  NOT NULL COMMENT '事件类型（routing key）',
  `payload`    json         NOT NULL COMMENT '事件负载',
  `attempts`   int          NOT NULL DEFAULT '0' COMMENT '累计失败次数',
  `reason`     varchar(512) NOT NULL DEFAULT '' COMMENT '最后一次发布失败原因',
  `failed_at`  datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '转入死信时间',
  PRIMARY KEY (`id`),
  KEY `idx_dead_letter_failed_at` (`failed_at`)
) ENGINE = InnoDB COMMENT = 'outbox 死信事件（重试耗尽）';

-- ---------------------------------------------------------------------------
-- 2. tj_trade
-- ---------------------------------------------------------------------------
SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = 'tj_trade' AND TABLE_NAME = 'outbox_event' AND COLUMN_NAME = 'attempts') = 0,
    'ALTER TABLE `tj_trade`.`outbox_event` ADD COLUMN `attempts` int NOT NULL DEFAULT ''0'' COMMENT ''发布失败次数'' AFTER `status`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = 'tj_trade' AND TABLE_NAME = 'outbox_event' AND COLUMN_NAME = 'next_attempt_at') = 0,
    'ALTER TABLE `tj_trade`.`outbox_event` ADD COLUMN `next_attempt_at` datetime DEFAULT NULL COMMENT ''下次可投递时间，NULL 表示立即可投'' AFTER `attempts`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

UPDATE `tj_trade`.`outbox_event` SET `attempts` = `retry_count` WHERE `attempts` = 0 AND `retry_count` > 0;

-- 用 LIKE 模板复制死信表结构（含索引）
CREATE TABLE IF NOT EXISTS `tj_trade`.`outbox_dead_letter` LIKE `tj_pay`.`outbox_dead_letter`;

-- ---------------------------------------------------------------------------
-- 3. tj_promotion
-- ---------------------------------------------------------------------------
SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = 'tj_promotion' AND TABLE_NAME = 'outbox_event' AND COLUMN_NAME = 'attempts') = 0,
    'ALTER TABLE `tj_promotion`.`outbox_event` ADD COLUMN `attempts` int NOT NULL DEFAULT ''0'' COMMENT ''发布失败次数'' AFTER `status`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = 'tj_promotion' AND TABLE_NAME = 'outbox_event' AND COLUMN_NAME = 'next_attempt_at') = 0,
    'ALTER TABLE `tj_promotion`.`outbox_event` ADD COLUMN `next_attempt_at` datetime DEFAULT NULL COMMENT ''下次可投递时间，NULL 表示立即可投'' AFTER `attempts`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

UPDATE `tj_promotion`.`outbox_event` SET `attempts` = `retry_count` WHERE `attempts` = 0 AND `retry_count` > 0;

CREATE TABLE IF NOT EXISTS `tj_promotion`.`outbox_dead_letter` LIKE `tj_pay`.`outbox_dead_letter`;

-- ---------------------------------------------------------------------------
-- 4. tj_user
-- ---------------------------------------------------------------------------
SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = 'tj_user' AND TABLE_NAME = 'outbox_event' AND COLUMN_NAME = 'attempts') = 0,
    'ALTER TABLE `tj_user`.`outbox_event` ADD COLUMN `attempts` int NOT NULL DEFAULT ''0'' COMMENT ''发布失败次数'' AFTER `status`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = 'tj_user' AND TABLE_NAME = 'outbox_event' AND COLUMN_NAME = 'next_attempt_at') = 0,
    'ALTER TABLE `tj_user`.`outbox_event` ADD COLUMN `next_attempt_at` datetime DEFAULT NULL COMMENT ''下次可投递时间，NULL 表示立即可投'' AFTER `attempts`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

UPDATE `tj_user`.`outbox_event` SET `attempts` = `retry_count` WHERE `attempts` = 0 AND `retry_count` > 0;

CREATE TABLE IF NOT EXISTS `tj_user`.`outbox_dead_letter` LIKE `tj_pay`.`outbox_dead_letter`;
