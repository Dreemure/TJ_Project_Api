-- =============================================================================
-- 死信归档：把「已处理且超过保留期」的死信搬进归档表，再从死信表删除
-- =============================================================================
-- 用途：outbox_dead_letter 只保留最近 30 天已处理的死信，避免无限增长；
--       历史死信（含处理备注）进 outbox_dead_letter_archive，可按 id/trade_no 回溯。
--
-- 用法（手工执行；需要 tj_pay / tj_trade / tj_promotion / tj_user 的写权限）：
--   mysql --host=tj-mysql --user=root -p -t < scripts/outbox-archive.sql
--   只预演不删除：先在 mysql 里跑 SELECT 部分，或把 DELETE 换成 SELECT 查看行数。
--
-- 生产由 k8s/infra/outbox/archive-cronjob.yaml 每天 03:30 自动执行；
-- 该 CronJob 的 ConfigMap 内联 SQL 与本文件逐字一致（本文件是副本，改一处要同步另一处）。
--
-- 保留期：30 天。改保留期需同步改 CronJob；归档表已存在时不需要重新迁移。
-- 幂等：REPLACE INTO 按主键 id 覆盖归档行，随后同条件 DELETE；
--       即使 REPLACE 与 DELETE 之间进程被杀，重跑也不会重复或丢数据。
-- 边界：只搬 resolved_at 非空且早于 NOW()-INTERVAL 30 DAY 的行；
--       未处理死信（resolved_at IS NULL）永远留在死信表，等人工处理。
-- =============================================================================

SET NAMES utf8mb4;

-- ----------------------------------------------------------------------------
-- tj_pay
-- ----------------------------------------------------------------------------
REPLACE INTO `tj_pay`.`outbox_dead_letter_archive`
  (`id`, `trade_no`, `event_type`, `payload`, `attempts`, `reason`,
   `failed_at`, `resolved_at`, `resolved_note`, `archived_at`)
SELECT `id`, `trade_no`, `event_type`, `payload`, `attempts`, `reason`,
       `failed_at`, `resolved_at`, `resolved_note`, NOW()
FROM `tj_pay`.`outbox_dead_letter`
WHERE `resolved_at` IS NOT NULL
  AND `resolved_at` < NOW() - INTERVAL 30 DAY;

DELETE FROM `tj_pay`.`outbox_dead_letter`
WHERE `resolved_at` IS NOT NULL
  AND `resolved_at` < NOW() - INTERVAL 30 DAY;

-- ----------------------------------------------------------------------------
-- tj_trade
-- ----------------------------------------------------------------------------
REPLACE INTO `tj_trade`.`outbox_dead_letter_archive`
  (`id`, `trade_no`, `event_type`, `payload`, `attempts`, `reason`,
   `failed_at`, `resolved_at`, `resolved_note`, `archived_at`)
SELECT `id`, `trade_no`, `event_type`, `payload`, `attempts`, `reason`,
       `failed_at`, `resolved_at`, `resolved_note`, NOW()
FROM `tj_trade`.`outbox_dead_letter`
WHERE `resolved_at` IS NOT NULL
  AND `resolved_at` < NOW() - INTERVAL 30 DAY;

DELETE FROM `tj_trade`.`outbox_dead_letter`
WHERE `resolved_at` IS NOT NULL
  AND `resolved_at` < NOW() - INTERVAL 30 DAY;

-- ----------------------------------------------------------------------------
-- tj_promotion
-- ----------------------------------------------------------------------------
REPLACE INTO `tj_promotion`.`outbox_dead_letter_archive`
  (`id`, `trade_no`, `event_type`, `payload`, `attempts`, `reason`,
   `failed_at`, `resolved_at`, `resolved_note`, `archived_at`)
SELECT `id`, `trade_no`, `event_type`, `payload`, `attempts`, `reason`,
       `failed_at`, `resolved_at`, `resolved_note`, NOW()
FROM `tj_promotion`.`outbox_dead_letter`
WHERE `resolved_at` IS NOT NULL
  AND `resolved_at` < NOW() - INTERVAL 30 DAY;

DELETE FROM `tj_promotion`.`outbox_dead_letter`
WHERE `resolved_at` IS NOT NULL
  AND `resolved_at` < NOW() - INTERVAL 30 DAY;

-- ----------------------------------------------------------------------------
-- tj_user
-- ----------------------------------------------------------------------------
REPLACE INTO `tj_user`.`outbox_dead_letter_archive`
  (`id`, `trade_no`, `event_type`, `payload`, `attempts`, `reason`,
   `failed_at`, `resolved_at`, `resolved_note`, `archived_at`)
SELECT `id`, `trade_no`, `event_type`, `payload`, `attempts`, `reason`,
       `failed_at`, `resolved_at`, `resolved_note`, NOW()
FROM `tj_user`.`outbox_dead_letter`
WHERE `resolved_at` IS NOT NULL
  AND `resolved_at` < NOW() - INTERVAL 30 DAY;

DELETE FROM `tj_user`.`outbox_dead_letter`
WHERE `resolved_at` IS NOT NULL
  AND `resolved_at` < NOW() - INTERVAL 30 DAY;
