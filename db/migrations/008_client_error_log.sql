-- ============================================================================
-- 前端错误上报日志表（portal / admin）
-- 数据库：tj_auth
-- 说明：
--   - 由 tj-auth 的 POST /v2/client-errors 匿名写入（app 枚举 portal/admin、限流 30 条/分钟/IP）
--   - 管理端通过 GET /v2/client-errors 查询（system:error:view 或 ROLE_ADMIN）
--   - 只存 message/stack/url/user_agent，不落请求体、token、手机号等敏感数据
-- ============================================================================
CREATE TABLE IF NOT EXISTS `tj_auth`.`client_error_log` (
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
