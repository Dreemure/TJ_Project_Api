-- ============================================================================
-- 数据库：tj_search
-- 内容：用户兴趣与搜索辅助数据
-- 本文件是 V1 基线：由 db/schema.sql 机械拆出（去掉 DROP/CREATE DATABASE 与 USE），
-- 只在空库上执行一次；已有库由 baseline-on-migrate 标记到 V1 后跳过。
-- ============================================================================
SET NAMES utf8mb4;


-- 表：interests
-- 结构：tj_search.interests
DROP TABLE IF EXISTS `interests`;
CREATE TABLE IF NOT EXISTS `interests` (
  `id` bigint NOT NULL COMMENT '主键，对应用户id',
  `interests` varchar(255) DEFAULT NULL COMMENT '感兴趣的二级分类id，以逗号分隔，例如：120,220,330',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户兴趣表，保存感兴趣的二级分类id';

-- 初始化数据：tj_search.interests
DELETE FROM `interests`;
INSERT INTO `interests` (`id`, `interests`, `create_time`, `update_time`) VALUES
	(2, '2002,2054,2001', '2022-07-22 16:29:22', '2022-12-10 10:34:47'),
	(129, '2002,2054,2004', '2022-10-26 10:16:58', '2022-11-29 15:24:25');
