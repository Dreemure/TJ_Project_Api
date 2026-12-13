-- ============================================================================
-- V4：outbox 死信「已处理」标记 + 死信归档表（2026-12-13）—— tj-promotion
-- ============================================================================
-- 背景：V1__baseline.sql 已冻结，执行过 V1 的旧库不会重跑 V1；本迁移把 H3 的
--       结构增量补到已发布库。新库（已执行最新 V1）执行时全部为 no-op。
-- 作用：
--   1) outbox_dead_letter 增加 resolved_at / resolved_note。人工处理死信后写入
--      （重发成功或确认放弃），NULL 表示未处理，供巡检脚本统计「未处理死信」；
--   2) 增加 idx_dead_letter_resolved_at，支撑未处理死信查询与归档扫描；
--   3) 新建 outbox_dead_letter_archive（列同死信 + archived_at）。由
--      k8s/infra/outbox/archive-cronjob.yaml 每天 03:30 把 resolved_at 超过
--      30 天的死信搬入归档表并从死信表删除。
-- 约束：
--   * MySQL 8 没有 ADD COLUMN IF NOT EXISTS，用 information_schema 判断后动态
--     执行 DDL，脚本可重复执行（第二次全部为 no-op）；已手工加过同名列的库跳过。
--   * 只改结构、不动数据；存量死信 resolved_at 保持 NULL（视为未处理）。
--   * 归档 CronJob 不建归档表，必须先执行本迁移并等应用启动完成，再启用定时任务。
--   * 后续结构变更追加下一个版本号，不要修改本文件或 V1。
-- ============================================================================
USE `tj_promotion`;

-- ----------------------------------------------------------------------------
-- 1. outbox_dead_letter.resolved_at：人工处理时间；NULL = 未处理
-- ----------------------------------------------------------------------------
SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = 'tj_promotion' AND TABLE_NAME = 'outbox_dead_letter' AND COLUMN_NAME = 'resolved_at') = 0,
    'ALTER TABLE `tj_promotion`.`outbox_dead_letter` ADD COLUMN `resolved_at` datetime DEFAULT NULL COMMENT ''人工处理时间（重发成功或确认放弃）；NULL 表示未处理'' AFTER `failed_at`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ----------------------------------------------------------------------------
-- 2. outbox_dead_letter.resolved_note：人工处理备注（处理方式、工单号等）
-- ----------------------------------------------------------------------------
SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = 'tj_promotion' AND TABLE_NAME = 'outbox_dead_letter' AND COLUMN_NAME = 'resolved_note') = 0,
    'ALTER TABLE `tj_promotion`.`outbox_dead_letter` ADD COLUMN `resolved_note` varchar(255) DEFAULT NULL COMMENT ''人工处理备注（处理方式、工单号等）'' AFTER `resolved_at`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ----------------------------------------------------------------------------
-- 3. 索引：未处理死信列表（resolved_at IS NULL）与归档扫描都走它
-- ----------------------------------------------------------------------------
SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = 'tj_promotion' AND TABLE_NAME = 'outbox_dead_letter' AND INDEX_NAME = 'idx_dead_letter_resolved_at') = 0,
    'ALTER TABLE `tj_promotion`.`outbox_dead_letter` ADD KEY `idx_dead_letter_resolved_at` (`resolved_at`)',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ----------------------------------------------------------------------------
-- 4. 死信归档表：结构 = outbox_dead_letter 全部列 + archived_at
--    显式建表（不用 LIKE），避免依赖 tj_pay 库先建好
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `tj_promotion`.`outbox_dead_letter_archive` (
  `id`            bigint       NOT NULL COMMENT '原 outbox_event.id',
  `trade_no`      varchar(64)  NOT NULL COMMENT '业务单号（原 aggregate_id）',
  `event_type`    varchar(64)  NOT NULL COMMENT '事件类型（routing key）',
  `payload`       json         NOT NULL COMMENT '事件负载',
  `attempts`      int          NOT NULL DEFAULT '0' COMMENT '累计失败次数',
  `reason`        varchar(512) NOT NULL DEFAULT '' COMMENT '最后一次发布失败原因',
  `failed_at`     datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '转入死信时间',
  `resolved_at`   datetime     DEFAULT NULL COMMENT '人工处理时间（重发成功或确认放弃）',
  `resolved_note` varchar(255) DEFAULT NULL COMMENT '人工处理备注（处理方式、工单号等）',
  `archived_at`   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '归档时间（由归档 CronJob 写入）',
  PRIMARY KEY (`id`),
  KEY `idx_dead_letter_archive_archived_at` (`archived_at`)
) ENGINE = InnoDB COMMENT = 'outbox 死信归档（已处理且超过保留期）';
