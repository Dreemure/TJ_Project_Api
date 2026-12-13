-- =============================================================================
-- outbox 巡检：四库统一视图（只读，不改数据）
-- =============================================================================
-- 回答两个问题：
--   1) tj_pay / tj_trade / tj_promotion / tj_user 各自还有多少事件没发出去？
--      待处理、退避中、接近死信、已死信（未处理 / 已处理）分别是多少？
--   2) 最近 5 条死信是什么（按库、按 failed_at 倒序）？
--
-- 用法：
--   mysql --host=tj-mysql --user=<只读或 root> -p -t < scripts/outbox-inspect.sql
--   -t 输出表格；结果可直接贴到故障记录 / 工单。
--   也可以进 mysql 控制台后 `source D:/tjxj/TJ_Project_Api/scripts/outbox-inspect.sql`。
--
-- 输出：
--   结果集 1：每库一行，字段见列别名（pending_due / backing_off / near_dead /
--             dead_letter_total / dead_letter_unresolved / dead_letter_resolved /
--             last_failed_at）。计数全为 0 的库也会出现。
--   结果集 2：每库最近 5 条死信（共最多 20 行），含 reason 前 120 字与处理状态。
--
-- 处理死信（人工）：确认原因后二选一：
--   -- 重发成功或确认放弃，标记已处理（归档 CronJob 30 天后会把它搬走）
--   UPDATE `tj_pay`.`outbox_dead_letter`
--      SET `resolved_at` = NOW(), `resolved_note` = '重发成功 / 工单 OPS-123'
--    WHERE `id` = <id>;
--   重发本身：把 outbox_event.status 置 0、attempts 置 0 让 OutboxRelay 再扫，
--   或在业务侧重新触发事件；注意 id 相同才需要清理死信行。
--
-- 与归档脚本的关系：本脚本只读；归档见 scripts/outbox-archive.sql（每天 03:30
-- 由 k8s/infra/outbox/archive-cronjob.yaml 执行）。
-- =============================================================================

SET NAMES utf8mb4;

-- ----------------------------------------------------------------------------
-- 结果集 1：每库一行汇总
--   pending_due     待发布且到点可发（status=0 且 next_attempt_at 为空/已到）
--   backing_off     待发布但仍在退避窗口内（status=0 且 next_attempt_at 在未来）
--   near_dead       attempts >= 5，下一次失败就会进死信（OutboxRelay 默认 6 次）
--   dead_letter_*   outbox_dead_letter 行数（总 / 未处理 / 已处理）
--   last_failed_at  最近一条死信的转入时间
-- ----------------------------------------------------------------------------
SELECT 'tj_pay' AS db_name,
       (SELECT COUNT(*) FROM `tj_pay`.`outbox_event`
         WHERE `status` = 0 AND (`next_attempt_at` IS NULL OR `next_attempt_at` <= NOW())) AS pending_due,
       (SELECT COUNT(*) FROM `tj_pay`.`outbox_event`
         WHERE `status` = 0 AND `next_attempt_at` > NOW()) AS backing_off,
       (SELECT COUNT(*) FROM `tj_pay`.`outbox_event`
         WHERE `status` = 0 AND `attempts` >= 5) AS near_dead,
       (SELECT COUNT(*) FROM `tj_pay`.`outbox_dead_letter`) AS dead_letter_total,
       (SELECT COUNT(*) FROM `tj_pay`.`outbox_dead_letter`
         WHERE `resolved_at` IS NULL) AS dead_letter_unresolved,
       (SELECT COUNT(*) FROM `tj_pay`.`outbox_dead_letter`
         WHERE `resolved_at` IS NOT NULL) AS dead_letter_resolved,
       (SELECT MAX(`failed_at`) FROM `tj_pay`.`outbox_dead_letter`) AS last_failed_at
UNION ALL
SELECT 'tj_trade' AS db_name,
       (SELECT COUNT(*) FROM `tj_trade`.`outbox_event`
         WHERE `status` = 0 AND (`next_attempt_at` IS NULL OR `next_attempt_at` <= NOW())),
       (SELECT COUNT(*) FROM `tj_trade`.`outbox_event`
         WHERE `status` = 0 AND `next_attempt_at` > NOW()),
       (SELECT COUNT(*) FROM `tj_trade`.`outbox_event`
         WHERE `status` = 0 AND `attempts` >= 5),
       (SELECT COUNT(*) FROM `tj_trade`.`outbox_dead_letter`),
       (SELECT COUNT(*) FROM `tj_trade`.`outbox_dead_letter` WHERE `resolved_at` IS NULL),
       (SELECT COUNT(*) FROM `tj_trade`.`outbox_dead_letter` WHERE `resolved_at` IS NOT NULL),
       (SELECT MAX(`failed_at`) FROM `tj_trade`.`outbox_dead_letter`)
UNION ALL
SELECT 'tj_promotion' AS db_name,
       (SELECT COUNT(*) FROM `tj_promotion`.`outbox_event`
         WHERE `status` = 0 AND (`next_attempt_at` IS NULL OR `next_attempt_at` <= NOW())),
       (SELECT COUNT(*) FROM `tj_promotion`.`outbox_event`
         WHERE `status` = 0 AND `next_attempt_at` > NOW()),
       (SELECT COUNT(*) FROM `tj_promotion`.`outbox_event`
         WHERE `status` = 0 AND `attempts` >= 5),
       (SELECT COUNT(*) FROM `tj_promotion`.`outbox_dead_letter`),
       (SELECT COUNT(*) FROM `tj_promotion`.`outbox_dead_letter` WHERE `resolved_at` IS NULL),
       (SELECT COUNT(*) FROM `tj_promotion`.`outbox_dead_letter` WHERE `resolved_at` IS NOT NULL),
       (SELECT MAX(`failed_at`) FROM `tj_promotion`.`outbox_dead_letter`)
UNION ALL
SELECT 'tj_user' AS db_name,
       (SELECT COUNT(*) FROM `tj_user`.`outbox_event`
         WHERE `status` = 0 AND (`next_attempt_at` IS NULL OR `next_attempt_at` <= NOW())),
       (SELECT COUNT(*) FROM `tj_user`.`outbox_event`
         WHERE `status` = 0 AND `next_attempt_at` > NOW()),
       (SELECT COUNT(*) FROM `tj_user`.`outbox_event`
         WHERE `status` = 0 AND `attempts` >= 5),
       (SELECT COUNT(*) FROM `tj_user`.`outbox_dead_letter`),
       (SELECT COUNT(*) FROM `tj_user`.`outbox_dead_letter` WHERE `resolved_at` IS NULL),
       (SELECT COUNT(*) FROM `tj_user`.`outbox_dead_letter` WHERE `resolved_at` IS NOT NULL),
       (SELECT MAX(`failed_at`) FROM `tj_user`.`outbox_dead_letter`);

-- ----------------------------------------------------------------------------
-- 结果集 2：每库最近 5 条死信
-- ----------------------------------------------------------------------------
(SELECT 'tj_pay' AS db_name, `id`, `trade_no`, `event_type`, `attempts`,
        LEFT(`reason`, 120) AS reason_120, `failed_at`, `resolved_at`, `resolved_note`
   FROM `tj_pay`.`outbox_dead_letter`
  ORDER BY `failed_at` DESC, `id` DESC
  LIMIT 5)
UNION ALL
(SELECT 'tj_trade', `id`, `trade_no`, `event_type`, `attempts`,
        LEFT(`reason`, 120), `failed_at`, `resolved_at`, `resolved_note`
   FROM `tj_trade`.`outbox_dead_letter`
  ORDER BY `failed_at` DESC, `id` DESC
  LIMIT 5)
UNION ALL
(SELECT 'tj_promotion', `id`, `trade_no`, `event_type`, `attempts`,
        LEFT(`reason`, 120), `failed_at`, `resolved_at`, `resolved_note`
   FROM `tj_promotion`.`outbox_dead_letter`
  ORDER BY `failed_at` DESC, `id` DESC
  LIMIT 5)
UNION ALL
(SELECT 'tj_user', `id`, `trade_no`, `event_type`, `attempts`,
        LEFT(`reason`, 120), `failed_at`, `resolved_at`, `resolved_note`
   FROM `tj_user`.`outbox_dead_letter`
  ORDER BY `failed_at` DESC, `id` DESC
  LIMIT 5);
