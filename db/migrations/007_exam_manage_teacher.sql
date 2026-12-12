-- 教师（role 3）授予题库维护权限码 exam:manage
-- 现有库执行本脚本即可；新库直接用 db/schema.sql 的种子（已含 role 3 授权）

-- 1. 确保权限码存在（新库 schema 已含，已有库可能没有）
INSERT INTO `tj_auth`.`privilege`
    (`id`, `menu_id`, `intro`, `method`, `uri`, `code`, `internal`, `create_time`, `update_time`, `creater`, `updater`, `dep_id`, `deleted`)
SELECT 1900000000000000008, 0, '权限码：考试维护', '', '', 'exam:manage', 1, NOW(), NOW(), 1, 1, 0, 0
WHERE NOT EXISTS (SELECT 1 FROM `tj_auth`.`privilege` WHERE `code` = 'exam:manage');

-- 2. 授予教师角色（role_id = 3）；已存在则跳过
INSERT INTO `tj_auth`.`role_privilege` (`id`, `role_id`, `privilege_id`)
SELECT 78, 3, 1900000000000000008
WHERE NOT EXISTS (
    SELECT 1 FROM `tj_auth`.`role_privilege`
    WHERE `role_id` = 3 AND `privilege_id` = 1900000000000000008
);
