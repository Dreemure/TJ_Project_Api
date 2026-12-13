-- ============================================================================
-- 数据库：tj_remark
-- 内容：点赞与收藏记录
-- 本文件是 V1 基线：由 db/schema.sql 机械拆出（去掉 DROP/CREATE DATABASE 与 USE），
-- 只在空库上执行一次；已有库由 baseline-on-migrate 标记到 V1 后跳过。
-- ============================================================================
SET NAMES utf8mb4;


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
