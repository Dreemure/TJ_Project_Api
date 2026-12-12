-- ============================================================================
-- outbox 模式：事件表与消费幂等表（每个业务库各建一份）
-- 适用：tj_pay、tj_trade、tj_promotion、tj_user（含小程序账号库）
-- 说明：
--   1. outbox_event 与业务数据在同一事务写入，由 tj-common 的 OutboxRelay 扫描发布；
--   2. processed_event 供消费端做幂等，eventId 唯一；
--   3. 两表都放在业务库而非独立库，才能与业务写入共事务。
-- ============================================================================

-- tj_pay ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `tj_pay`.`outbox_event` (
  `id`             bigint       NOT NULL COMMENT '主键（雪花）',
  `aggregate_type` varchar(32)  NOT NULL COMMENT '聚合类型',
  `aggregate_id`   varchar(64)  NOT NULL COMMENT '聚合 id',
  `event_type`     varchar(64)  NOT NULL COMMENT '事件类型（routing key）',
  `payload`        json         NOT NULL COMMENT '事件负载',
  `status`         tinyint      NOT NULL DEFAULT '0' COMMENT '0 待发布 1 已发布',
  `retry_count`    int          NOT NULL DEFAULT '0' COMMENT '发布失败次数',
  `created_at`     datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at`     datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_outbox_status_id` (`status`, `id`)
) ENGINE = InnoDB COMMENT = 'outbox 事件表';

CREATE TABLE IF NOT EXISTS `tj_pay`.`processed_event` (
  `event_id`     varchar(64) NOT NULL COMMENT '事件 id',
  `processed_at` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`event_id`)
) ENGINE = InnoDB COMMENT = '已消费事件（幂等）';

-- tj_trade -------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `tj_trade`.`outbox_event` LIKE `tj_pay`.`outbox_event`;
CREATE TABLE IF NOT EXISTS `tj_trade`.`processed_event` LIKE `tj_pay`.`processed_event`;

-- tj_promotion ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `tj_promotion`.`outbox_event` LIKE `tj_pay`.`outbox_event`;
CREATE TABLE IF NOT EXISTS `tj_promotion`.`processed_event` LIKE `tj_pay`.`processed_event`;

-- tj_user --------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `tj_user`.`outbox_event` LIKE `tj_pay`.`outbox_event`;
CREATE TABLE IF NOT EXISTS `tj_user`.`processed_event` LIKE `tj_pay`.`processed_event`;
