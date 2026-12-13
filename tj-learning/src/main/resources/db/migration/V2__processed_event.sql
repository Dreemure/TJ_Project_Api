-- =============================================================================
-- V2：消费端幂等表（2026-12-13）—— tj_learning
-- =============================================================================
-- 背景：outbox 是至少一次投递，relay 在 publish 后、标记前宕机或租约丢失会重投；
--       learning 的 listenLessonPay 需要按消息头 outboxEventId 做消费端去重。
--       V1__baseline.sql 由 db/schema.sql 生成且已冻结，旧库没有 processed_event 表，
--       这里补建（新库执行时同样生效）。
-- 说明：业务侧 mq_consume_record 认领与 uk_user_course 唯一键仍保留，作为
--       无 header 手动回放的兜底。
-- 约束：脚本幂等，可重复执行；后续结构变更一律追加 V3+，不要修改本文件或 V1。
-- =============================================================================
USE `tj_learning`;

-- 表：processed_event —— 消费端幂等标记，event_id 形如 learning/order.pay/<outboxEventId>
CREATE TABLE IF NOT EXISTS `processed_event` (
  `event_id`     varchar(64) NOT NULL COMMENT '幂等键：<service>/<eventType>/<outboxEventId>',
  `processed_at` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次消费时间',
  PRIMARY KEY (`event_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '已消费事件（幂等）';
