-- 由 scripts/generate-flyway-baselines.mjs 从 db/schema.sql 生成，请勿手改。
-- 源库：tj_auth
-- 修改表结构时：先改 db/schema.sql，再运行脚本重新生成；已有库的增量另加 V2__*.sql。

USE `tj_auth`;

-- 表：account_role
-- 结构：tj_auth.account_role
DROP TABLE IF EXISTS `account_role`;
CREATE TABLE IF NOT EXISTS `account_role` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `account_id` bigint NOT NULL COMMENT '账户id',
  `role_id` bigint NOT NULL COMMENT '角色id',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账户、角色关联表';

-- 初始化数据：tj_auth.account_role
DELETE FROM `account_role`;
INSERT INTO `account_role` (`id`, `account_id`, `role_id`) VALUES
	(1, 1, 1);

-- 表：login_record
-- 结构：tj_auth.login_record
DROP TABLE IF EXISTS `login_record`;
CREATE TABLE IF NOT EXISTS `login_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id` bigint NOT NULL COMMENT '用户id',
  `cell_phone` varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '手机号密文',
  `login_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '登录时间',
  `logout_time` datetime DEFAULT NULL COMMENT '登出时间',
  `duration` bigint DEFAULT '0' COMMENT '登录时长，单位是秒',
  `ipv4` varchar(15) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT '' COMMENT 'ip地址',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=349 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='登录信息记录表';

-- 初始化数据：tj_auth.login_record
DELETE FROM `login_record`;
INSERT INTO `login_record` (`id`, `user_id`, `cell_phone`, `login_time`, `logout_time`, `duration`, `ipv4`) VALUES
	(1, 1, '', '2022-07-12 16:09:08', NULL, 0, '192.168.150.1'),
	(2, 1, '', '2022-07-12 16:18:54', NULL,  0, '192.168.150.1'),
	(3, 2, '', '2022-07-12 16:43:47', NULL,  0, '192.168.150.1'),
	(4, 2, '', '2022-07-12 16:48:21', NULL,  0, '192.168.150.1'),
	(5, 2, '', '2022-07-12 18:01:46', NULL,  0, '192.168.150.1'),
	(6, 2, '', '2022-07-13 12:35:29', NULL, 0, '0:0:0:0:0:0:0:1'),
	(7, 2, '', '2022-07-14 11:06:59', NULL, 0, '192.168.150.1'),
	(8, 2, '', '2022-07-14 11:08:47', NULL,  0, '192.168.150.1'),
	(9, 2, '', '2022-07-14 11:13:44', NULL,  0, '192.168.150.1'),
	(10, 1, '', '2022-07-14 11:16:02', NULL,  0, '192.168.150.1'),
	(11, 2, '', '2022-07-14 11:58:38', NULL,  0, '192.168.150.1'),
	(12, 2, '', '2022-07-14 11:58:50', NULL,  0, '192.168.150.1'),
	(13, 2, '', '2022-07-14 11:58:53', NULL,  0, '192.168.150.1'),
	(14, 2, '', '2022-07-14 11:58:55', NULL,  0, '192.168.150.1'),
	(15, 2, '', '2022-07-14 11:58:57', NULL,  0, '192.168.150.1'),
	(16, 2, '', '2022-07-14 11:59:15', NULL,  0, '192.168.150.1'),
	(17, 2, '', '2022-07-14 11:59:16', NULL,  0, '192.168.150.1'),
	(18, 2, '13500010002', '2022-07-14 11:59:17', NULL,  0, '192.168.150.1'),
	(19, 2, '', '2022-07-14 11:59:18', NULL,  0, '192.168.150.1'),
	(20, 2, '', '2022-07-14 11:59:20', NULL, 0, '192.168.150.1'),
	(21, 2, '', '2022-07-14 11:59:29', NULL,  0, '192.168.150.1'),
	(22, 2, '', '2022-07-14 12:05:37', NULL,  0, '192.168.150.1'),
	(23, 2, '', '2022-07-14 15:16:56', NULL,  0, '192.168.150.1'),
	(24, 2, '', '2022-07-14 15:17:06', NULL,  0, '192.168.150.1'),
	(25, 2, '', '2022-07-14 15:31:09', NULL,0, '192.168.150.1'),
	(26, 2, '', '2022-07-14 15:31:18', NULL, 0, '192.168.150.1'),
	(27, 2, '', '2022-07-14 15:31:19', NULL, 0, '192.168.150.1'),
	(28, 2, '', '2022-07-14 15:31:20', NULL, 0, '192.168.150.1'),
	(29, 2, '', '2022-07-14 15:31:21', NULL, 0, '192.168.150.1'),
	(30, 2, '', '2022-07-14 15:31:23', NULL, 0, '192.168.150.1'),
	(31, 1, '', '2022-07-14 15:31:55', NULL, 0, '192.168.150.1'),
	(32, 1, '', '2022-07-18 12:15:18', NULL, 0, '192.168.150.1'),
	(33, 2, '', '2022-07-18 16:29:16', NULL, 0, '192.168.150.1'),
	(34, 2, '', '2022-07-18 16:30:44', NULL, 0, '192.168.150.1'),
	(35, 1548941336596471809, '', '2022-07-19 10:59:13', NULL, 0, '192.168.150.1'),
	(36, 2, '', '2022-07-19 10:59:59', NULL, 0, '192.168.150.1'),
	(37, 2, '', '2022-07-19 11:59:23', NULL,  0, '192.168.150.1'),
	(38, 1, '', '2022-07-20 15:34:11', NULL, 0, '172.17.2.134'),
	(39, 1, '', '2022-07-20 15:41:42', NULL, 0, '172.17.2.134'),
	(40, 2, '', '2022-07-20 15:42:20', NULL, 0, '172.17.2.134'),
	(41, 1, '', '2022-07-20 15:44:24', NULL, 0, '172.17.2.134'),
	(42, 1, '', '2022-07-20 15:44:46', NULL, 0, '172.17.2.134'),
	(43, 1, '', '2022-07-20 15:50:35', NULL, 0, '172.17.2.134'),
	(44, 1, '', '2022-07-20 15:50:40', NULL, 0, '172.17.2.134'),
	(45, 1, '', '2022-07-20 15:50:59', NULL, 0, '172.17.2.134'),
	(46, 1, '', '2022-07-20 15:51:00', NULL, 0, '172.17.2.134'),
	(47, 1, '', '2022-07-20 15:51:03', NULL, 0, '172.17.2.134'),
	(48, 1, '', '2022-07-20 15:52:04', NULL, 0, '172.17.2.134'),
	(49, 1, '', '2022-07-20 15:55:30', NULL, 0, '172.17.2.134'),
	(50, 1, '', '2022-07-20 15:56:27', NULL, 0, '172.17.2.134'),
	(51, 1, '', '2022-07-20 15:56:28', NULL, 0, '172.17.2.134'),
	(52, 1, '', '2022-07-20 15:57:31', NULL,0, '172.17.2.134'),
	(53, 1, '', '2022-07-20 16:00:24', NULL, 0, '172.17.2.134'),
	(54, 1, '', '2022-07-20 16:02:28', NULL,  0, '172.17.2.134'),
	(55, 1, '', '2022-07-20 16:03:44', NULL, 0, '172.17.2.134'),
	(56, 1, '', '2022-07-20 16:04:22', NULL, 0, '172.17.2.134'),
	(57, 1, '', '2022-07-20 16:12:26', NULL, 0, '172.16.1.3'),
	(58, 1, '', '2022-07-20 16:12:39', NULL, 0, '172.16.1.3'),
	(59, 1, '', '2022-07-20 16:12:56', NULL, 0, '172.16.1.3'),
	(60, 1, '', '2022-07-20 16:22:35', NULL, 0, '192.168.150.1'),
	(61, 2, '', '2022-07-20 16:53:43', NULL, 0, '172.17.2.134'),
	(62, 2, '', '2022-07-20 16:53:48', NULL, 0, '172.17.2.134'),
	(63, 2, '', '2022-07-20 16:53:51', NULL, 0, '172.17.2.134'),
	(64, 2, '', '2022-07-20 16:54:13', NULL, 0, '172.17.2.134'),
	(65, 1, '', '2022-07-26 16:22:56', NULL, 0, '172.16.17.246'),
	(66, 1, '', '2022-07-26 16:36:25', NULL, 0, '172.16.17.246'),
	(67, 1, '', '2022-07-26 17:03:07', NULL, 0, '172.16.17.246'),
	(68, 1553265440045744129, '', '2022-07-30 14:25:49', NULL, 0, '172.17.2.129'),
	(69, 2, NULL, '2022-08-24 21:22:15', NULL,0, '192.168.150.1'),
	(70, 2, NULL, '2022-08-27 15:47:51', NULL, 0, '192.168.150.1'),
	(71, 1, NULL, '2022-09-03 09:40:29', NULL, 0, '192.168.150.1'),
	(72, 1, NULL, '2022-09-03 09:41:20', NULL,0, '192.168.150.1'),
	(73, 1, NULL, '2022-09-03 09:45:21', NULL,0, '192.168.150.1'),
	(74, 1, NULL, '2022-09-03 09:47:18', NULL,0, '192.168.150.1'),
	(75, 2, NULL, '2022-09-05 09:16:55', NULL,0, '192.168.150.1'),
	(76, 1, NULL, '2022-09-05 19:54:55', NULL,0, '192.168.150.1'),
	(77, 2, NULL, '2022-09-05 20:42:23', NULL,0, '192.168.150.1'),
	(78, 1, NULL, '2022-09-23 22:01:40', NULL,0, '172.18.0.1'),
	(79, 1, NULL, '2022-09-26 09:25:18', NULL,0, '192.168.150.1'),
	(80, 1, NULL, '2022-09-26 09:40:34', NULL,0, '192.168.150.1'),
	(81, 1, NULL, '2022-09-26 09:42:15', NULL,0, '192.168.150.1'),
	(82, 1, NULL, '2022-09-26 09:45:30', NULL,0, '192.168.150.1'),
	(83, 1, NULL, '2022-09-26 09:47:13', NULL,0, '192.168.150.1'),
	(84, 1, NULL, '2022-09-27 15:40:50', NULL, 0, '192.168.150.1'),
	(85, 1, NULL, '2022-09-27 15:42:48', NULL,0, '192.168.150.1'),
	(86, 1, NULL, '2022-09-27 16:13:10', NULL,0, '192.168.150.1'),
	(87, 1, NULL, '2022-09-27 21:06:46', NULL,0, '192.168.150.1'),
	(88, 1, NULL, '2022-09-27 21:06:55', NULL,0, '192.168.150.1'),
	(89, 1, NULL, '2022-09-27 21:08:18', NULL,0, '192.168.150.1'),
	(90, 1, NULL, '2022-09-27 21:10:07', NULL, 0, '192.168.150.1'),
	(91, 1, NULL, '2022-09-27 21:10:20', NULL,0, '192.168.150.1'),
	(92, 1, NULL, '2022-09-27 21:10:58', NULL,0, '192.168.150.1'),
	(93, 1, NULL, '2022-09-27 21:12:09', NULL,0, '192.168.150.1'),
	(94, 1, NULL, '2022-09-27 21:12:13', NULL,0, '192.168.150.1'),
	(95, 1, NULL, '2022-09-27 21:12:33', NULL,0, '192.168.150.1'),
	(96, 1, NULL, '2022-09-27 21:12:55', NULL, 0, '192.168.150.1'),
	(97, 1, NULL, '2022-09-27 21:14:03', NULL,0, '192.168.150.1'),
	(98, 1, NULL, '2022-09-27 21:14:07', NULL,0, '192.168.150.1'),
	(99, 1, NULL, '2022-09-27 21:15:49', NULL,0, '192.168.150.1'),
	(100, 1, NULL, '2022-09-27 21:15:53', NULL,0, '192.168.150.1');

-- 学习项目不保留明文历史数据；登录记录由运行中的应用使用 AES-GCM 写入。
DELETE FROM `login_record`;

-- 表：menu
-- 结构：tj_auth.menu
DROP TABLE IF EXISTS `menu`;
CREATE TABLE IF NOT EXISTS `menu` (
  `id` bigint NOT NULL COMMENT '主键',
  `parent_id` bigint DEFAULT '0' COMMENT '父菜单id，默认0代表没有父菜单',
  `has_children` tinyint DEFAULT '0' COMMENT '是否有子菜单，默认false',
  `label` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT '' COMMENT '菜单文本',
  `path` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT '' COMMENT '菜单路径',
  `icon` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT '' COMMENT '菜单图标',
  `priority` tinyint NOT NULL DEFAULT '127' COMMENT '顺序，默认127',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `creater` bigint NOT NULL DEFAULT '0' COMMENT '创建者id',
  `updater` bigint NOT NULL DEFAULT '0' COMMENT '更新者id',
  `dep_id` bigint NOT NULL DEFAULT '0' COMMENT '部门id',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除，默认0',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='菜单权限表';

-- 初始化数据：tj_auth.menu
DELETE FROM `menu`;
INSERT INTO `menu` (`id`, `parent_id`, `has_children`, `label`, `path`, `icon`, `priority`, `create_time`, `update_time`, `creater`, `updater`, `dep_id`, `deleted`) VALUES
	(1556986085563703298, 0, 1, '用户管理', '', 'el-icon-user', 1, '2022-08-09 20:49:44', '2022-08-09 20:52:29', 1, 1, 0, 0),
	(1556986682094395393, 1556986085563703298, 0, '教师管理', '/user/teacher', 'el-icon-teacher', 1, '2022-08-09 20:52:07', '2022-08-09 20:53:07', 1, 1, 0, 0),
	(1556986990644174849, 1556986085563703298, 0, '学员管理', '/user/student', 'el-icon-student', 2, '2022-08-09 20:53:20', '2022-08-09 20:53:20', 1, 1, 0, 0),
	(1556987054242406401, 1556986085563703298, 0, '员工管理', '/user/staff', 'el-icon-staff', 3, '2022-08-09 20:53:35', '2022-08-09 20:53:35', 1, 1, 0, 0),
	(1556998349205295106, 0, 1, '课程管理', '', 'el-icon-course', 1, '2022-08-09 21:38:28', '2022-08-09 21:39:31', 1, 1, 0, 0),
	(1556998613249314817, 1556998349205295106, 0, '课程列表', '/curriculum/index', 'el-icon-course', 1, '2022-08-09 21:39:31', '2023-04-13 15:01:00', 1, 1, 0, 0),
	(1556998734871547905, 1556998349205295106, 0, '添加课程', '/curriculum/add', 'el-icon-add', 2, '2022-08-09 21:40:00', '2023-04-13 15:01:57', 1, 1, 0, 0),
	(1557000680558841857, 1556998349205295106, 0, '媒资管理', '/curriculum/media', 'el-icon-add', 3, '2022-08-09 21:47:44', '2023-04-13 15:02:07', 1, 1, 0, 0),
	(1557001505213534209, 0, 1, '题目管理', '', 'el-icon-add', 1, '2022-08-09 21:51:01', '2022-08-09 21:51:19', 1, 1, 0, 0),
	(1557001580157358082, 1557001505213534209, 0, '题目列表', '', 'el-icon-add', 1, '2022-08-09 21:51:19', '2022-08-09 21:51:19', 1, 1, 0, 0);

-- 表：privilege
-- 结构：tj_auth.privilege
DROP TABLE IF EXISTS `privilege`;
CREATE TABLE IF NOT EXISTS `privilege` (
  `id` bigint NOT NULL COMMENT '主键',
  `menu_id` bigint DEFAULT NULL COMMENT '菜单id',
  `intro` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT '' COMMENT '权限说明',
  `method` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT '' COMMENT 'API权限的请求方式',
  `uri` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT '' COMMENT 'API权限的请求路径',
  `code` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '权限码（方法级 @PreAuthorize 使用，唯一）',
  `internal` tinyint DEFAULT '0' COMMENT '是否是内部接口权限，默认false(0)',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `creater` bigint NOT NULL DEFAULT '0' COMMENT '创建者id',
  `updater` bigint NOT NULL DEFAULT '0' COMMENT '更新者id',
  `dep_id` bigint NOT NULL DEFAULT '0' COMMENT '部门id',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除，默认0',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='路径权限表';

-- 初始化数据：tj_auth.privilege
DELETE FROM `privilege`;
INSERT INTO `privilege` (`id`, `menu_id`, `intro`, `method`, `uri`, `code`, `internal`, `create_time`, `update_time`, `creater`, `updater`, `dep_id`, `deleted`) VALUES
	(1557005424819982337, 1556987054242406401, '分页员工列表', 'GET', '/staffs', 'staff:view', 0, '2022-08-09 22:06:35', '2022-08-09 22:06:35', 1, 1, 0, 0),
	(1557005525541998594, 1556987054242406401, '根据id查询员工', 'GET', '/staffs/{id}', 'staff:view', 0, '2022-08-09 22:06:59', '2022-08-09 22:06:59', 1, 1, 0, 0),
	(1557005839510818818, 1556987054242406401, '新增员工', 'POST', '/staffs', 'staff:manage', 0, '2022-08-09 22:08:14', '2022-08-09 22:08:14', 1, 1, 0, 0),
	(1557005973875347458, 1556987054242406401, '修改员工', 'PUT', '/staffs/{id}', 'staff:manage', 0, '2022-08-09 22:08:46', '2022-08-09 22:08:46', 1, 1, 0, 0),
	(1557007543350403074, 1556986682094395393, '查询教师', 'GET', '/teachers/{id}', 'teacher:view', 0, '2022-08-09 22:15:00', '2022-08-09 22:15:00', 1, 1, 0, 0),
	(1557007626800275457, 1556986682094395393, '查询教师列表', 'GET', '/teachers', 'teacher:view', 0, '2022-08-09 22:15:20', '2022-08-09 22:15:20', 1, 1, 0, 0),
	(1557007726217863170, 1556986682094395393, '新增教师', 'POST', '/teachers', 'teacher:manage', 0, '2022-08-09 22:15:44', '2022-08-09 22:15:44', 1, 1, 0, 0),
	(1557007787190460418, 1556986682094395393, '修改教师', 'PUT', '/teachers/{teacherId}', 'teacher:manage', 0, '2022-08-09 22:15:59', '2022-08-09 22:15:59', 1, 1, 0, 0),
	(1557008134843736066, 1556986990644174849, '学员列表', 'GET', '/students', 'student:view', 0, '2022-08-09 22:17:21', '2022-08-09 22:17:21', 1, 1, 0, 0),
	(1557008347989876737, 1556986990644174849, '查询学员', 'GET', '/students/{id}', 'student:view', 0, '2022-08-09 22:18:12', '2022-08-09 22:18:12', 1, 1, 0, 0),
	(1557009553579646977, 1556986085563703298, '重置密码', 'PUT', '/users/{id}/password/default', 'user:reset-password', 0, '2022-08-09 22:23:00', '2022-08-09 22:24:02', 1, 1, 0, 0),
	(1557010206007828481, 1556987054242406401, '禁用用户', 'PUT', '/users/{id}/status/{status}', 'user:manage', 0, '2022-08-09 22:25:35', '2022-08-09 22:25:35', 1, 1, 0, 0),
	(1646407434288848898, 1556998613249314817, '分页查询课程', 'GET', '/courses/page', 'course:view', 0, '2023-04-13 14:58:15', '2023-04-13 14:58:15', 0, 0, 0, 0),
	(1900000000000000001, 0, '权限码：角色查看', '', '', 'role:view', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000002, 0, '权限码：角色维护', '', '', 'role:manage', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000003, 0, '权限码：权限查看', '', '', 'privilege:view', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000004, 0, '权限码：权限维护', '', '', 'privilege:manage', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000005, 0, '权限码：菜单查看', '', '', 'menu:view', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000006, 0, '权限码：菜单维护', '', '', 'menu:manage', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000007, 0, '权限码：前端错误日志查看', '', '', 'system:error:view', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000008, 0, '权限码：考试维护', '', '', 'exam:manage', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000009, 0, '权限码：学习维护', '', '', 'learning:manage', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000010, 0, '权限码：数据维护', '', '', 'data:manage', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000011, 0, '权限码：消息维护', '', '', 'message:manage', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000012, 0, '权限码：营销维护', '', '', 'promotion:manage', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000013, 0, '权限码：用户查看', '', '', 'user:view', 1, '2026-12-13 00:00:00', '2026-12-13 00:00:00', 1, 1, 0, 0),
	(1900000000000000014, 0, '权限码：主观题批阅', '', '', 'exam:review', 1, '2026-12-14 00:00:00', '2026-12-14 00:00:00', 1, 1, 0, 0),
	(1900000000000000015, 0, '权限码：课程维护', '', '', 'course:manage', 1, '2026-12-14 00:00:00', '2026-12-14 00:00:00', 1, 1, 0, 0),
	(1900000000000000016, 0, '权限码：订单查看', '', '', 'order:view', 1, '2026-12-14 00:00:00', '2026-12-14 00:00:00', 1, 1, 0, 0),
	(1900000000000000017, 0, '权限码：退款审批', '', '', 'refund:manage', 1, '2026-12-14 00:00:00', '2026-12-14 00:00:00', 1, 1, 0, 0);

-- 表：role
-- 结构：tj_auth.role
DROP TABLE IF EXISTS `role`;
CREATE TABLE IF NOT EXISTS `role` (
  `id` bigint NOT NULL COMMENT '主键',
  `code` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '角色代号，例如：admin',
  `name` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '角色名称',
  `type` tinyint DEFAULT '1' COMMENT '角色类型：0-固定角色（不可选）1-自定义角色',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `creater` bigint NOT NULL DEFAULT '0' COMMENT '创建者id',
  `updater` bigint NOT NULL DEFAULT '0' COMMENT '更新者id',
  `dep_id` bigint NOT NULL DEFAULT '0' COMMENT '部门id',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除，默认0',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色表';

-- 初始化数据：tj_auth.role
DELETE FROM `role`;
INSERT INTO `role` (`id`, `code`, `name`, `type`, `create_time`, `update_time`, `creater`, `updater`, `dep_id`, `deleted`) VALUES
	(1, 'admin', '超级管理员', 1, '2022-06-16 10:18:12', '2022-09-29 21:13:20', 1, 1, 0, 0),
	(2, 'student', '学员', 0, '2022-06-16 17:51:30', '2022-07-12 09:13:06', 1, 1, 0, 0),
	(3, 'teacher', '教师', 0, '2022-07-12 09:12:28', '2022-07-12 09:27:30', 1, 1, 0, 0),
	(4, 'sys-manager', '系统管理员', 1, '2022-07-12 09:14:13', '2022-07-12 09:14:13', 1, 1, 0, 0),
	(5, 'finance', '财务专员', 1, '2022-07-12 09:19:30', '2022-07-12 09:28:07', 1, 1, 0, 0),
	(6, 'course-manager', '课程管理员', 1, '2022-07-12 09:28:27', '2022-07-12 09:28:27', 1, 1, 0, 0),
	(7, 'customer-service', '客服专员', 1, '2022-07-12 09:29:50', '2022-07-12 09:29:50', 1, 1, 0, 0);

-- 表：role_menu
-- 结构：tj_auth.role_menu
DROP TABLE IF EXISTS `role_menu`;
CREATE TABLE IF NOT EXISTS `role_menu` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `role_id` bigint NOT NULL COMMENT '角色id',
  `menu_id` bigint NOT NULL COMMENT '菜单id',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=11 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='菜单权限、角色关联表';

-- 初始化数据：tj_auth.role_menu
DELETE FROM `role_menu`;
INSERT INTO `role_menu` (`id`, `role_id`, `menu_id`) VALUES
	(1, 1, 1556986085563703298),
	(2, 1, 1556986682094395393),
	(3, 1, 1556986990644174849),
	(4, 1, 1556987054242406401),
	(5, 1, 1556998349205295106),
	(6, 1, 1556998613249314817),
	(7, 1, 1556998734871547905),
	(8, 1, 1557000680558841857),
	(9, 1, 1557001505213534209),
	(10, 1, 1557001580157358082);

-- 表：role_privilege
-- 结构：tj_auth.role_privilege
DROP TABLE IF EXISTS `role_privilege`;
CREATE TABLE IF NOT EXISTS `role_privilege` (
  `id` bigint NOT NULL AUTO_INCREMENT comment '主键',
  `role_id` bigint NOT NULL COMMENT '角色id',
  `privilege_id` bigint NOT NULL COMMENT '权限id',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=102 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='路径权限、角色关联表';

-- 初始化数据：tj_auth.role_privilege
-- 只保留真实存在的 privilege 行：原先 24/27/30/35 指向的 privilege 已不在种子中，属历史残留
DELETE FROM `role_privilege`;
INSERT INTO `role_privilege` (`id`, `role_id`, `privilege_id`) VALUES
	(25, 1, 1557005424819982337),
	(26, 1, 1557005525541998594),
	(28, 1, 1557005839510818818),
	(29, 1, 1557005973875347458),
	(31, 1, 1557007543350403074),
	(32, 1, 1557007626800275457),
	(33, 1, 1557007726217863170),
	(34, 1, 1557007787190460418),
	(36, 1, 1557008134843736066),
	(37, 1, 1557008347989876737),
	(38, 1, 1557009553579646977),
	(39, 1, 1557010206007828481),
	(40, 1, 1646407434288848898),
	(41, 1, 1900000000000000001),
	(42, 1, 1900000000000000002),
	(43, 1, 1900000000000000003),
	(44, 1, 1900000000000000004),
	(45, 1, 1900000000000000005),
	(46, 1, 1900000000000000006),
	-- 业务管理码：授给员工类角色 1(超级管理员)/4(系统管理员)/5(财务专员)/6(课程管理员)/7(客服专员)，保持原 hasRole('STAFF') 放行范围；教师(3) 只授 exam:manage（题库维护）
	(48, 1, 1900000000000000008),
	(49, 4, 1900000000000000008),
	(50, 5, 1900000000000000008),
	(51, 6, 1900000000000000008),
	(52, 7, 1900000000000000008),
	(53, 1, 1900000000000000009),
	(54, 4, 1900000000000000009),
	(55, 5, 1900000000000000009),
	(56, 6, 1900000000000000009),
	(57, 7, 1900000000000000009),
	(58, 1, 1900000000000000010),
	(59, 4, 1900000000000000010),
	(60, 5, 1900000000000000010),
	(61, 6, 1900000000000000010),
	(62, 7, 1900000000000000010),
	(63, 1, 1900000000000000011),
	(64, 4, 1900000000000000011),
	(65, 5, 1900000000000000011),
	(66, 6, 1900000000000000011),
	(67, 7, 1900000000000000011),
	(68, 1, 1900000000000000012),
	(69, 4, 1900000000000000012),
	(70, 5, 1900000000000000012),
	(71, 6, 1900000000000000012),
	(72, 7, 1900000000000000012),
	(73, 1, 1900000000000000013),
	(74, 4, 1900000000000000013),
	(75, 5, 1900000000000000013),
	(76, 6, 1900000000000000013),
	(77, 7, 1900000000000000013),
	(78, 3, 1900000000000000008),
	(79, 1, 1900000000000000007),
	-- 主观题批阅 exam:review：超级管理员(1)、教师(3)、课程管理员(6)
	(80, 1, 1900000000000000014),
	(81, 3, 1900000000000000014),
	(82, 6, 1900000000000000014),
	-- 课程查看 course:view（除已有 role 1 外，补给教师(3)及员工类角色 4/5/6/7）
	(83, 3, 1646407434288848898),
	(84, 4, 1646407434288848898),
	(85, 5, 1646407434288848898),
	(86, 6, 1646407434288848898),
	(87, 7, 1646407434288848898),
	-- 课程维护 course:manage：员工类角色 1/4/5/6/7 + 教师(3)（教师归属由 CourseAccessGuard 二次校验，分类写接口另加 STAFF 角色限制）
	(88, 1, 1900000000000000015),
	(89, 3, 1900000000000000015),
	(90, 4, 1900000000000000015),
	(91, 5, 1900000000000000015),
	(92, 6, 1900000000000000015),
	(93, 7, 1900000000000000015),
	-- 订单查看 order:view：超级管理员(1)、系统管理员(4)、财务专员(5)、客服专员(7)
	(94, 1, 1900000000000000016),
	(95, 4, 1900000000000000016),
	(96, 5, 1900000000000000016),
	(97, 7, 1900000000000000016),
	-- 退款审批 refund:manage：超级管理员(1)、系统管理员(4)、财务专员(5)、客服专员(7)
	(98, 1, 1900000000000000017),
	(99, 4, 1900000000000000017),
	(100, 5, 1900000000000000017),
	(101, 7, 1900000000000000017);

-- 表：security_audit_log
-- 结构：tj_auth.security_audit_log
CREATE TABLE IF NOT EXISTS `security_audit_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `event` varchar(64) NOT NULL COMMENT '事件类型',
  `account` varchar(128) DEFAULT NULL COMMENT '账号（脱敏）',
  `detail` text COMMENT '事件详情（JSON，已脱敏）',
  `ip` varchar(45) DEFAULT NULL COMMENT '客户端IP',
  `user_agent` varchar(512) DEFAULT NULL COMMENT 'User-Agent',
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '事件时间',
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_event_created_at` (`event`, `created_at`) USING BTREE,
  KEY `idx_created_at` (`created_at`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='安全审计日志';

-- 表：client_error_log
-- 结构：tj_auth.client_error_log
-- 说明：前端错误上报（POST /v2/client-errors 匿名写入，管理端查询）；表结构已包含在本文件中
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

-- ============================================================================
-- 数据库：tj_course
-- 内容：课程、课程目录、题目、教师与课程评价
-- ============================================================================
