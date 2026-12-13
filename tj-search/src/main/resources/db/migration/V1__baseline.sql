-- 由 scripts/generate-flyway-baselines.mjs 从 db/schema.sql 生成，请勿手改。
-- 源库：tj_search
-- 修改表结构时：先改 db/schema.sql，再运行脚本重新生成；已有库的增量另加 V2__*.sql。

USE `tj_search`;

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

-- ============================================================================
-- 数据库：tj_trade
-- 内容：购物车、订单、订单明细与退款申请
-- ============================================================================
