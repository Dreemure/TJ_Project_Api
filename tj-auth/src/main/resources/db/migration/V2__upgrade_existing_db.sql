-- =============================================================================
-- V2：旧库升级（2026-12-13）—— tj_auth
-- =============================================================================
-- 背景：V1__baseline.sql 已冻结。执行过 V1 的旧库在 flyway_schema_history 里
--       只有 baseline 记录，Flyway 不会重跑 V1，因此旧库缺少本轮新增的结构与种子。
-- 作用：补齐 system:error:view 权限码及其角色关联、client_error_log 表。
-- 约束：脚本幂等，可重复执行；新库（已执行 V1）执行时全部为 no-op。
--       后续结构变更一律追加 V3+，不要再修改本文件或 V1。
-- 修订：2026-12-13 第 2 节的 role_privilege 写入改为按权限码幂等插入（P1），不再写死 id=79。
-- =============================================================================
USE `tj_auth`;

-- -----------------------------------------------------------------------------
-- 1. 权限码种子：system:error:view（管理端查询前端错误日志）
-- -----------------------------------------------------------------------------
INSERT INTO `privilege` (`id`, `menu_id`, `intro`, `method`, `uri`, `code`, `internal`,
                         `create_time`, `update_time`, `creater`, `updater`, `dep_id`, `deleted`)
VALUES (1900000000000000007, 0, '权限码：前端错误日志查看', '', '', 'system:error:view', 1,
        '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0)
ON DUPLICATE KEY UPDATE
    `menu_id`     = VALUES(`menu_id`),
    `intro`       = VALUES(`intro`),
    `method`      = VALUES(`method`),
    `uri`         = VALUES(`uri`),
    `code`        = VALUES(`code`),
    `internal`    = VALUES(`internal`),
    `update_time` = VALUES(`update_time`),
    `deleted`     = VALUES(`deleted`);

-- -----------------------------------------------------------------------------
-- 2. 角色-权限关联：把 system:error:view 授予超级管理员（role_id=1）
--    幂等写法：不写死 role_privilege.id —— 旧库的 AUTO_INCREMENT 位置不可预期，
--    写死 id 在已回填/已重排的库上会撞主键；若该 id 恰好被别的角色占用，
--    ON DUPLICATE KEY UPDATE 还会改写那一行关联（错授权）。
--    这里按权限码取 privilege.id，并且只在关联不存在时插入：
--    新库（V1 已含该关联）为 no-op，旧库（缺关联）补一行，重复执行不产生重复行。
--    注意 role_privilege 上没有 (role_id, privilege_id) 唯一键，幂等性由 NOT EXISTS 保证，
--    不能只靠 INSERT IGNORE。
-- -----------------------------------------------------------------------------
INSERT INTO `role_privilege` (`role_id`, `privilege_id`)
SELECT 1, p.`id`
FROM `privilege` p
WHERE p.`code` = 'system:error:view'
  AND NOT EXISTS (
      SELECT 1
      FROM `role_privilege` rp
      WHERE rp.`role_id` = 1
        AND rp.`privilege_id` = p.`id`
  );

-- 历史写法（已废止，仅作追溯）：写死 id=79，只在"旧库 AUTO_INCREMENT 恰好停在 79 且该 id 空闲"时成立。
-- INSERT INTO `role_privilege` (`id`, `role_id`, `privilege_id`)
-- VALUES (79, 1, 1900000000000000007)
-- ON DUPLICATE KEY UPDATE
--     `role_id`      = VALUES(`role_id`),
--     `privilege_id` = VALUES(`privilege_id`);

-- -----------------------------------------------------------------------------
-- 3. 前端错误日志表（POST /v2/client-errors 匿名写入，管理端查询）
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `client_error_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `app` varchar(16) NOT NULL COMMENT '来源应用：portal / admin',
  `level` varchar(8) NOT NULL DEFAULT 'error' COMMENT '错误级别：error / warn / info',
  `message` varchar(500) NOT NULL COMMENT '错误信息（超长截断）',
  `stack` text COMMENT '错误堆栈（最多保留 4000 字符）',
  `url` varchar(255) DEFAULT NULL COMMENT '出错页面地址',
  `user_id` bigint DEFAULT NULL COMMENT '登录用户ID，未登录为空',
  `user_agent` varchar(255) DEFAULT NULL COMMENT '浏览器 User-Agent',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '上报时间',
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_app_level_created_at` (`app`, `level`, `created_at`) USING BTREE,
  KEY `idx_created_at` (`created_at`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='前端错误日志';
