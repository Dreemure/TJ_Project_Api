-- =============================================================================
-- V2：旧库升级（2026-12-13）—— tj_user
-- =============================================================================
-- 背景：V1__baseline.sql 已冻结。执行过 V1 的旧库在 flyway_schema_history 里
--       只有 baseline 记录，Flyway 不会重跑 V1，因此旧库缺少本轮新增的结构。
-- 作用：补小程序账号表 mp_account；outbox 重试升级——outbox_event 补
--       attempts / next_attempt_at 与索引，新建 processed_event、outbox_dead_letter。
-- 约束：脚本幂等，可重复执行；新库（已执行 V1）执行时全部为 no-op。
--       后续结构变更一律追加 V3+，不要修改本文件或 V1。
-- =============================================================================
USE `tj_user`;

-- -----------------------------------------------------------------------------
-- 1. 小程序账号表（本服务独立维护；由小程序 BFF 迁移并入 schema.sql）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `mp_account` (
  `id` bigint NOT NULL COMMENT '小程序账号id（雪花，由应用侧生成）',
  `openid` varchar(64) DEFAULT NULL COMMENT '微信小程序 openid；手机号登录时可能为空',
  `unionid` varchar(64) DEFAULT NULL COMMENT '开放平台 unionid，小程序绑定开放平台后才有',
  `cell_phone` varchar(11) DEFAULT NULL COMMENT '手机号；未授权时为空',
  `name` varchar(64) DEFAULT NULL COMMENT '昵称（微信昵称或用户自填）',
  `icon` varchar(512) DEFAULT NULL COMMENT '头像地址',
  `gender` tinyint NOT NULL DEFAULT '0' COMMENT '性别：0-未知，1-男，2-女',
  `email` varchar(255) DEFAULT NULL COMMENT '邮箱',
  `birthday` date DEFAULT NULL COMMENT '生日',
  `province` varchar(32) DEFAULT NULL COMMENT '省',
  `city` varchar(32) DEFAULT NULL COMMENT '市',
  `intro` varchar(512) DEFAULT NULL COMMENT '个人介绍',
  `link_user_id` bigint DEFAULT NULL COMMENT '按手机号只读匹配到的 tj_user.user.id；NULL 表示纯小程序账号',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '账号状态：0-禁用，1-正常',
  `last_login_time` datetime DEFAULT NULL COMMENT '最近一次登录时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  -- MySQL 的唯一索引允许多个 NULL，所以“手机号登录时 openid 为空”不会互相冲突；
  -- 反过来，同一个 openid 也只能有一行（并发首登时靠它兜住重复插入）。
  UNIQUE KEY `uk_mp_openid` (`openid`),
  UNIQUE KEY `uk_mp_cell_phone` (`cell_phone`),
  KEY `idx_mp_link_user` (`link_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='小程序账号表（本服务独立维护）';

-- -----------------------------------------------------------------------------
-- 2. outbox_event：旧库已存在（无 attempts / next_attempt_at），新库由 V1 建好
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `outbox_event` (
  `id`              bigint       NOT NULL COMMENT '主键（雪花）',
  `aggregate_type`  varchar(32)  NOT NULL COMMENT '聚合类型',
  `aggregate_id`    varchar(64)  NOT NULL COMMENT '聚合 id',
  `event_type`      varchar(64)  NOT NULL COMMENT '事件类型（routing key）',
  `payload`         json         NOT NULL COMMENT '事件负载',
  `status`          tinyint      NOT NULL DEFAULT '0' COMMENT '0 待发布 1 已发布 2 死信',
  `attempts`        int          NOT NULL DEFAULT '0' COMMENT '发布失败次数',
  `next_attempt_at` datetime     DEFAULT NULL COMMENT '下次可投递时间，NULL 表示立即可投',
  `retry_count`     int          NOT NULL DEFAULT '0' COMMENT '发布失败次数（保留兼容）',
  `created_at`      datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`      datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_outbox_status_id` (`status`, `id`),
  KEY `idx_outbox_next_attempt` (`status`, `next_attempt_at`)
) ENGINE = InnoDB COMMENT = 'outbox 事件表';

-- 仅当旧表缺列时 ALTER（MySQL 8 没有 ADD COLUMN IF NOT EXISTS）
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

SET @ddl := IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = 'tj_user' AND TABLE_NAME = 'outbox_event' AND INDEX_NAME = 'idx_outbox_next_attempt') = 0,
    'ALTER TABLE `tj_user`.`outbox_event` ADD KEY `idx_outbox_next_attempt` (`status`, `next_attempt_at`)',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 历史失败次数回填（新库无数据，等同于空操作）
UPDATE `tj_user`.`outbox_event`
SET `attempts` = `retry_count`
WHERE `attempts` = 0 AND `retry_count` > 0;

-- -----------------------------------------------------------------------------
-- 3. 消费端幂等表（旧库可能已由 006_outbox 建过，IF NOT EXISTS 兜底）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `processed_event` (
  `event_id`     varchar(64) NOT NULL COMMENT '事件 id',
  `processed_at` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`event_id`)
) ENGINE = InnoDB COMMENT = '已消费事件（幂等）';

-- -----------------------------------------------------------------------------
-- 4. 死信表：重试耗尽的事件复制到这里，outbox_event.status 置 2
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `outbox_dead_letter` (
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
