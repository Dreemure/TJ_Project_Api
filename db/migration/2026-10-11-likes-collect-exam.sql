-- =============================================================================
-- 增量迁移脚本（在**已有数据**的库上执行）
-- =============================================================================
--
-- ⚠️ 为什么需要这个文件，而不是直接跑 db/schema.sql：
--    `db/schema.sql` 是**整库导出**（含 10 个 `DROP DATABASE`、63 个 `DROP TABLE`、
--    44 个 `DELETE FROM`），它的用途是「从空库重建一份和当前一致的结构」。
--    **在有数据的库上执行它会清库。**
--
--    本文件只做「本轮新增的结构变更」，全部幂等，可以重复执行：
--      · 3 张新表：tj_exam.exam_record / tj_exam.exam_record_detail / tj_remark.collect_record
--      · tj_message.user_inbox 新增 2 列：biz_id / biz_type
--
-- 对应功能：
--    · exam_record / exam_record_detail → 练习与考试（tj-exam 的 ExamController）
--    · collect_record                   → 收藏（tj-remark 的 CollectRecordController）
--    · user_inbox.biz_id / biz_type     → 消息点击跳转（tj-message 的 UserInboxDTO）
--
-- 执行方式（示例）：
--    docker exec -i TJ-mysql mysql -uroot -proot < db/migration/2026-10-11-likes-collect-exam.sql
--    或：mysql -h127.0.0.1 -P3306 -uroot -proot < db/migration/2026-10-11-likes-collect-exam.sql
--
-- 说明：本文件只动「本轮新增」的部分，不改动任何已有表/已有列，因此不会影响存量数据。
-- =============================================================================


-- -----------------------------------------------------------------------------
-- 1. tj_exam：练习 / 考试
-- -----------------------------------------------------------------------------
CREATE DATABASE IF NOT EXISTS `tj_exam`
    /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci */;

USE `tj_exam`;

-- 考试/练习记录：一次作答 = 一条记录。前端「我的考试」列表与考试详情都读这张表。
CREATE TABLE IF NOT EXISTS `exam_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '考试记录id',
  `user_id` bigint NOT NULL COMMENT '学员id',
  `course_id` bigint DEFAULT NULL COMMENT '课程id',
  `course_name` varchar(128) DEFAULT NULL COMMENT '课程名称（冗余，避免列表页回查课程）',
  `section_id` bigint DEFAULT NULL COMMENT '小节id，练习按小节组织',
  `section_name` varchar(128) DEFAULT NULL COMMENT '小节名称（冗余）',
  `exam_name` varchar(128) DEFAULT NULL COMMENT '考试/测试名称',
  `exam_type` tinyint NOT NULL DEFAULT '1' COMMENT '类型：1练习，2考试',
  `score` int NOT NULL DEFAULT '0' COMMENT '得分',
  `total_score` int NOT NULL DEFAULT '0' COMMENT '总分',
  `passed` tinyint NOT NULL DEFAULT '0' COMMENT '是否通过：0否，1是',
  `duration` int NOT NULL DEFAULT '0' COMMENT '作答时长（秒）',
  `commit_time` datetime DEFAULT NULL COMMENT '交卷时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_user_commit` (`user_id`,`commit_time`) USING BTREE,
  KEY `idx_section` (`section_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='考试/练习记录表';

-- 作答明细：一条记录对应多道题的作答，用于「考试详情」回显每题的对错与得分。
CREATE TABLE IF NOT EXISTS `exam_record_detail` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键id',
  `record_id` bigint NOT NULL COMMENT '考试记录id',
  `question_id` bigint NOT NULL COMMENT '题目id',
  `question_name` varchar(512) DEFAULT NULL COMMENT '题干（冗余，详情页直接展示）',
  `question_type` tinyint DEFAULT NULL COMMENT '题目类型，1单选 2多选 3不定向 4判断 5主观',
  `options` json DEFAULT NULL COMMENT '选项快照，json数组',
  `answer` varchar(512) DEFAULT NULL COMMENT '用户答案，多选逗号分隔',
  `correct_answer` varchar(512) DEFAULT NULL COMMENT '正确答案，多选逗号分隔',
  `analysis` varchar(1024) DEFAULT NULL COMMENT '答案解析快照',
  `score` int NOT NULL DEFAULT '0' COMMENT '本题得分',
  `is_correct` tinyint NOT NULL DEFAULT '0' COMMENT '是否正确：0否，1是',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_record` (`record_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='考试作答明细表';


-- -----------------------------------------------------------------------------
-- 2. tj_remark：收藏
-- -----------------------------------------------------------------------------
CREATE DATABASE IF NOT EXISTS `tj_remark`
    /*!40100 DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci */;

USE `tj_remark`;

-- 收藏记录：与 liked_record 同属「用户对某个业务对象的标记关系」，
-- 所以沿用同样的 biz_id + biz_type 结构（bizType=COURSE 收藏课程）。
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


-- -----------------------------------------------------------------------------
-- 3. tj_message.user_inbox：消息跳转目标
-- -----------------------------------------------------------------------------
--
-- MySQL 8 没有 `ADD COLUMN IF NOT EXISTS`，所以用 INFORMATION_SCHEMA 判断后再动态执行，
-- 保证本文件可以重复执行（幂等）。直接写裸 `ALTER TABLE ... ADD COLUMN` 第二次会报
-- "Duplicate column name"。
--
-- ⚠️ 这两列目前**没有写入方**：通知生成逻辑（saveNoticeToInbox / saveNoticeListToInbox /
--    sentMessageToUser）还没有填它们，所以取值恒为 NULL。前端已按「有值才跳转」处理，
--    补写入方之前「点击消息」的语义只是标记已读。
USE `tj_message`;

SET @has_biz_id := (
  SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = 'tj_message' AND TABLE_NAME = 'user_inbox' AND COLUMN_NAME = 'biz_id'
);
SET @ddl := IF(@has_biz_id = 0,
  'ALTER TABLE `tj_message`.`user_inbox` ADD COLUMN `biz_id` bigint DEFAULT NULL COMMENT ''跳转目标的业务id，例如问答id/笔记id；系统通知为空'' AFTER `content`',
  'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @has_biz_type := (
  SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
  WHERE TABLE_SCHEMA = 'tj_message' AND TABLE_NAME = 'user_inbox' AND COLUMN_NAME = 'biz_type'
);
SET @ddl := IF(@has_biz_type = 0,
  'ALTER TABLE `tj_message`.`user_inbox` ADD COLUMN `biz_type` varchar(32) DEFAULT NULL COMMENT ''跳转目标的业务类型，如 QA/NOTE/COURSE；系统通知为空'' AFTER `biz_id`',
  'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;


-- =============================================================================
-- 执行结果自查（可选，手动跑一下确认）
-- =============================================================================
-- SELECT TABLE_SCHEMA, TABLE_NAME FROM INFORMATION_SCHEMA.TABLES
--   WHERE (TABLE_SCHEMA='tj_exam' AND TABLE_NAME IN ('exam_record','exam_record_detail'))
--      OR (TABLE_SCHEMA='tj_remark' AND TABLE_NAME='collect_record');
-- SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS
--   WHERE TABLE_SCHEMA='tj_message' AND TABLE_NAME='user_inbox' AND COLUMN_NAME IN ('biz_id','biz_type');
-- =============================================================================
