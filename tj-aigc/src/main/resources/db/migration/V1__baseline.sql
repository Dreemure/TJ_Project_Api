-- ============================================================================
-- 数据库：tj_aigc
-- 内容：学习助手会话、知识资料和调用统计
-- 本文件是 V1 基线：由 db/schema.sql 机械拆出（去掉 DROP/CREATE DATABASE 与 USE），
-- 只在空库上执行一次；已有库由 baseline-on-migrate 标记到 V1 后跳过。
-- ============================================================================
SET NAMES utf8mb4;


CREATE TABLE IF NOT EXISTS chat_session (
  user_id bigint NOT NULL,
  id char(36) NOT NULL,
  title varchar(80) NOT NULL,
  messages json NOT NULL COMMENT '最近的会话消息',
  updated_at bigint NOT NULL COMMENT '最后更新时间，Unix 毫秒',
  deleted tinyint NOT NULL DEFAULT 0 COMMENT '阻止已删除的旧 Redis 会话被重新导入',
  PRIMARY KEY (user_id, id),
  KEY idx_chat_session_history (user_id, deleted, updated_at, id)
) ENGINE=InnoDB COMMENT='学习助手会话';

CREATE TABLE IF NOT EXISTS ai_usage_daily (
  usage_day date NOT NULL COMMENT 'UTC 日期',
  user_id bigint NOT NULL,
  operation varchar(24) NOT NULL,
  model varchar(128) NOT NULL,
  result varchar(24) NOT NULL,
  calls bigint NOT NULL,
  input_tokens bigint NOT NULL,
  output_tokens bigint NOT NULL,
  usage_reports bigint NOT NULL COMMENT '上游返回用量的次数',
  estimated_cny decimal(20,8) DEFAULT NULL COMMENT '按已配置单价估算的费用，单位元',
  PRIMARY KEY (usage_day, user_id, operation, model, result),
  KEY idx_ai_usage_user_day (user_id, usage_day)
) ENGINE=InnoDB COMMENT='学习助手每日调用统计';

CREATE TABLE IF NOT EXISTS knowledge_document (
  id char(36) NOT NULL,
  title varchar(120) NOT NULL,
  source varchar(300) NOT NULL,
  text text NOT NULL,
  version int NOT NULL DEFAULT 1,
  status varchar(12) NOT NULL DEFAULT 'draft',
  published_version int DEFAULT NULL,
  published_title varchar(120) DEFAULT NULL,
  published_source varchar(300) DEFAULT NULL,
  embedding_model char(64) DEFAULT NULL COMMENT '接口与嵌入模型指纹',
  chunks json DEFAULT NULL COMMENT '发布后的资料片段与向量',
  updated_at datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  KEY idx_knowledge_search (embedding_model, published_version)
) ENGINE=InnoDB COMMENT='学习助手知识资料';
