-- =============================================================================
-- V2：旧库升级（2026-12-13）—— tj_course
-- =============================================================================
-- 背景：V1__baseline.sql 已冻结。执行过 V1 的旧库在 flyway_schema_history 里
--       只有 baseline 记录，Flyway 不会重跑 V1，因此旧库缺少本轮新增的结构。
-- 作用：补齐课程评价回复表 course_evaluation_reply。
-- 约束：脚本幂等，可重复执行；新库（已执行 V1）执行时全部为 no-op。
--       后续结构变更一律追加 V3+，不要修改本文件或 V1。
-- =============================================================================
USE `tj_course`;

CREATE TABLE IF NOT EXISTS `course_evaluation_reply` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `evaluation_id` BIGINT NOT NULL,
    `parent_id` BIGINT,
    `user_id` BIGINT NOT NULL,
    `content` VARCHAR(512) NOT NULL,
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    -- 按评价筛选并按回复 ID 分页。
    KEY `idx_evaluation_reply` (`evaluation_id`, `id`),
    CONSTRAINT `fk_reply_evaluation` FOREIGN KEY (`evaluation_id`)
        REFERENCES `tj_course`.`course_evaluation` (`id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
