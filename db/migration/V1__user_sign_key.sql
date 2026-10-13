-- ============================================================================
-- 请求签名公开密钥表（配合 docs/request-signing.md 的签名协议）
--
-- 为什么单独一个脚本而不是加到 db/schema.sql：
--   `db/schema.sql` 是**导入基线**（31 万字节，一次性建库用）。
--   往里追加会让"基线"和"增量"混在一起，以后没人分得清哪张表是本就有、
--   哪张是后来补的，也容易在重建库时漏掉增量。
--   所以约定：**基线不动，新增结构走 db/migration/ 下的独立脚本**。
--
-- 应用方式（在 tj_auth 库执行）：
--   mysql -h127.0.0.1 -P3306 -uroot -proot tj_auth < db/migration/V1__user_sign_key.sql
-- 或在客户端（Navicat/DataGrip）打开本文件、选中 tj_auth 库执行。
-- 脚本是幂等的（IF NOT EXISTS），重复执行安全。
-- ============================================================================

CREATE TABLE IF NOT EXISTS `user_sign_key` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `key_id` varchar(64) NOT NULL COMMENT '密钥标识（客户端生成，全局唯一）',
  `user_id` bigint NOT NULL COMMENT '所属用户id',
  `public_key` varchar(512) NOT NULL COMMENT '公开密钥，SPKI(DER) 的 Base64url 编码',
  `algorithm` varchar(32) NOT NULL DEFAULT 'ES256' COMMENT '算法：ES256（ECDSA P-256 + SHA-256）',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '状态：1启用，0停用（停用后验签直接拒绝）',
  `last_used_time` datetime DEFAULT NULL COMMENT '最近一次验签成功时间（用于识别僵尸密钥）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除',
  PRIMARY KEY (`id`) USING BTREE,
  -- key_id 必须唯一：验签时按它查公钥，重复会导致"查出两把密钥、用了错误的那把"
  UNIQUE KEY `uk_key_id` (`key_id`) USING BTREE,
  -- 按用户查（吊销某用户的全部密钥、限制同一用户最多几把）走这个索引
  KEY `idx_user_id` (`user_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='请求签名公开密钥表';
