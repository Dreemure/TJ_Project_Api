-- 由 scripts/generate-flyway-baselines.mjs 从 db/schema.sql 生成，请勿手改。
-- 源库：tj_remark
-- 修改表结构时：先改 db/schema.sql，再运行脚本重新生成；已有库的增量另加 V2__*.sql。

USE `tj_remark`;

-- 表：liked_record
-- 结构：tj_remark.liked_record
DROP TABLE IF EXISTS `liked_record`;
CREATE TABLE IF NOT EXISTS `liked_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键id',
  `user_id` bigint NOT NULL COMMENT '用户id',
  `biz_id` bigint NOT NULL COMMENT '点赞的业务id',
  `biz_type` varchar(32) NOT NULL COMMENT '点赞的业务类型',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `uk_user_biz_type` (`user_id`,`biz_id`,`biz_type`) USING BTREE,
  KEY `idx_biz_type` (`biz_type`,`biz_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='点赞记录表';

-- 表：collect_record
-- 结构：tj_remark.collect_record
-- 收藏记录：与 liked_record 同属「用户对某个业务对象的标记关系」，
-- 所以沿用同样的 biz_id + biz_type 结构（bizType=COURSE 收藏课程）。
DROP TABLE IF EXISTS `collect_record`;
CREATE TABLE IF NOT EXISTS `collect_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键id',
  `user_id` bigint NOT NULL COMMENT '用户id',
  `biz_id` bigint NOT NULL COMMENT '收藏的业务id',
  `biz_type` varchar(32) NOT NULL DEFAULT 'COURSE' COMMENT '收藏的业务类型，如 COURSE',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `uk_user_biz` (`user_id`,`biz_id`,`biz_type`) USING BTREE,
  KEY `idx_user_create` (`user_id`,`create_time`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='收藏记录表';

-- ============================================================================
-- 数据库：tj_data
-- 内容：数据服务预留库，当前没有业务表
-- ============================================================================
