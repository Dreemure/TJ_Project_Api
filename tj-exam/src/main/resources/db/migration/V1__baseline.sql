-- 由 scripts/generate-flyway-baselines.mjs 从 db/schema.sql 生成，请勿手改。
-- 源库：tj_exam
-- 修改表结构时：先改 db/schema.sql，再运行脚本重新生成；已有库的增量另加 V2__*.sql。

USE `tj_exam`;

-- 表：question
-- 结构：tj_exam.question
DROP TABLE IF EXISTS `question`;
CREATE TABLE IF NOT EXISTS `question` (
  `id` bigint NOT NULL COMMENT '题目id',
  `name` varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '题干',
  `type` tinyint NOT NULL COMMENT '题目类型，1：单选题，2：多选题，3：不定向选择题，4：判断题，5：主观题',
  `cate_id1` bigint NOT NULL COMMENT '1级课程分类id',
  `cate_id2` bigint NOT NULL COMMENT '2级课程分类id',
  `cate_id3` bigint NOT NULL COMMENT '3级课程分类id',
  `difficulty` tinyint NOT NULL COMMENT '难易度，1：简单，2：中等，3：困难',
  `answer_times` int NOT NULL DEFAULT '0' COMMENT '回答次数',
  `correct_times` int NOT NULL DEFAULT '0' COMMENT '回答正确次数',
  `score` int NOT NULL COMMENT '分值',
  `dep_id` bigint DEFAULT NULL COMMENT '部门id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `creater` bigint NOT NULL DEFAULT '1' COMMENT '创建人',
  `updater` bigint NOT NULL DEFAULT '1' COMMENT '更新人',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='考试题目';

-- 初始化数据：tj_exam.question
DELETE FROM `question`;
INSERT INTO `question` (`id`, `name`, `type`, `cate_id1`, `cate_id2`, `cate_id3`, `difficulty`, `answer_times`, `correct_times`, `score`, `dep_id`, `create_time`, `update_time`, `creater`, `updater`) VALUES
	(1561504460092592130, 'Java的基本数据类型有几种？', 1, 1001, 2002, 3007, 1, 21, 20, 5, NULL, '2022-08-21 02:29:14', '2022-11-03 11:28:37', 1, 1),
	(1561505580659625985, 'JDk安装的步骤包括哪几步？', 2, 1001, 2002, 3007, 1, 18, 16, 5, NULL, '2022-08-21 02:34:04', '2022-11-03 11:28:42', 1, 1),
	(1561507025660268546, '下列类型哪些是线程安全的？', 2, 1001, 2002, 3007, 1, 21, 21, 5, NULL, '2022-08-21 02:40:17', '2022-11-03 11:28:50', 1, 1),
	(1566029032905007000, '<p>以下选项中，哪个在微服务调用中起到负载均衡的作用？</p>', 1, 1001, 2002, 3007, 2, 21, 15, 5, NULL, '2022-09-03 20:09:01', '2022-11-03 11:28:55', 1, 1),
	(1587999779978223618, 'Java之父是谁？', 1, 1001, 2002, 3371, 1, 21, 18, 5, NULL, '2022-11-03 10:47:05', '2022-11-03 11:29:06', 1, 1),
	(1589901500625817602, 'Html的结构类型元素有：head、body、arm、foot', 4, 1001, 2004, 3381, 1, 0, 0, 5, NULL, '2022-11-08 16:43:51', '2023-02-08 10:39:37', 1, 1);

-- 表：question_biz
-- 结构：tj_exam.question_biz
DROP TABLE IF EXISTS `question_biz`;
CREATE TABLE IF NOT EXISTS `question_biz` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `biz_id` bigint DEFAULT NULL COMMENT '业务id，要关联问题的某业务id，例如小节id',
  `question_id` bigint DEFAULT NULL COMMENT '问题id',
  PRIMARY KEY (`id`),
  UNIQUE KEY `biz_id` (`biz_id`,`question_id`)
) ENGINE=InnoDB AUTO_INCREMENT=147 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='问题和业务关联表，例如把小节id和问题id关联，一个小节下可以有多个问题';

-- 初始化数据：tj_exam.question_biz
DELETE FROM `question_biz`;
INSERT INTO `question_biz` (`id`, `biz_id`, `question_id`) VALUES
	(52, 1, 1561504460092592130),
	(53, 5, 1561505580659625985),
	(54, 8, 1561505580659625985),
	(55, 14, 1561504460092592130),
	(56, 14, 1561505580659625985),
	(57, 14, 1561507025660268546),
	(63, 27, 1561505580659625985),
	(64, 27, 1561507025660268546),
	(140, 29, 1561504460092592130),
	(139, 29, 1561505580659625985),
	(138, 29, 1587999779978223618),
	(141, 40, 1561505580659625985),
	(142, 40, 1561507025660268546),
	(65, 53, 1561505580659625985),
	(66, 53, 1561507025660268546),
	(67, 66, 1561505580659625985),
	(68, 66, 1561507025660268546),
	(145, 79, 1561505580659625985),
	(146, 79, 1561507025660268546),
	(14, 92, 1561505580659625985),
	(15, 92, 1561507025660268546),
	(102, 105, 1561505580659625985),
	(103, 105, 1561507025660268546),
	(104, 118, 1561505580659625985),
	(105, 118, 1561507025660268546),
	(128, 120, 1561507025660268546),
	(127, 120, 1566029032905007000),
	(126, 120, 1587999779978223618),
	(125, 120, 1589901500625817602),
	(132, 131, 1561504460092592130),
	(131, 131, 1561505580659625985),
	(130, 131, 1561507025660268546),
	(129, 131, 1587999779978223618),
	(91, 1550383240983875590, 1561504460092592130),
	(133, 1587990530850062342, 1561505580659625985),
	(134, 1587990530850062342, 1561507025660268546),
	(135, 1587991626851057665, 1561504460092592130),
	(136, 1587991626851057665, 1561505580659625985),
	(137, 1587991626851057665, 1561507025660268546),
	(122, 1589891033688305666, 1561507025660268546),
	(123, 1589891033688305666, 1566029032905007000),
	(124, 1589891033688305666, 1587999779978223618),
	(114, 1589906354734231554, 1561507025660268546),
	(115, 1589906354734231554, 1566029032905007000),
	(116, 1589906354734231554, 1587999779978223618);

-- 表：question_detail
-- 结构：tj_exam.question_detail
DROP TABLE IF EXISTS `question_detail`;
CREATE TABLE IF NOT EXISTS `question_detail` (
  `id` bigint NOT NULL COMMENT '题目id',
  `options` json DEFAULT NULL COMMENT '选择题选项，json数组格式',
  `answer` varchar(512) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '选择题正确答案1到10，如果有多个答案，中间使用逗号隔开，如果是判断题，1：代表正确，其他代表错误；主观题为参考答案',
  `analysis` varchar(1024) NOT NULL COMMENT '答案解析',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='考试题目映射表';

-- 初始化数据：tj_exam.question_detail
DELETE FROM `question_detail`;
INSERT INTO `question_detail` (`id`, `options`, `answer`, `analysis`) VALUES
	(1561504460092592130, '["6", "7", "8", "9"]', '3', '分别是：byte short int long float double char boolean'),
	(1561505580659625985, '["下载JDK", "安装JDK", "配置环境变量", "重启电脑", "配置classpath"]', '1,2,3', '安装完成JDK，只需要配置下环境变量即可，无需重启电脑，也无需配置classpath'),
	(1561507025660268546, '["HashMap", "ConcurrentHashMap", "SpringBuilder", "StringBuffer", "DatetimeFormatter"]', '2,4,5', 'HashMap和StringBuilder并未做线程安全的防范，使用时需要注意控制并发安全问题，尽量不要多线程共享使用'),
	(1566029032905007000, '["Feign", "Nacos", "Eureka", "Ribbon"]', '4', '<p>Feign主要用来做远程调用；Eureka和Nacos主要用来实现服务注册和发现的管理；只有Ribbon起到了负载均衡的作用。2</p>'),
	(1587999779978223618, '["詹姆斯.邦德", "詹姆斯.迪斯林", "詹姆斯.高斯林", "詹姆斯.卢卡斯"]', '3', '众所周知，毋庸置疑'),
	(1589901500625817602, NULL, '2', '错的很离谱');

-- 表：exam_record
-- 结构：tj_exam.exam_record
-- 考试/练习记录：一次作答 = 一条记录。前端「我的考试」列表与考试详情都读这张表。
DROP TABLE IF EXISTS `exam_record`;
CREATE TABLE IF NOT EXISTS `exam_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '考试记录id',
  `user_id` bigint NOT NULL COMMENT '学员id',
  `course_id` bigint DEFAULT NULL COMMENT '课程id',
  `course_name` varchar(128) DEFAULT NULL COMMENT '课程名称（冗余，避免列表页回查课程）',
  `section_id` bigint NOT NULL COMMENT '小节id，练习按小节组织（必填：缺它取题接口直接 400，且唯一索引判重需要它参与）',
  `section_name` varchar(128) DEFAULT NULL COMMENT '小节名称（冗余）',
  `exam_name` varchar(128) DEFAULT NULL COMMENT '考试/测试名称',
  `exam_type` tinyint NOT NULL DEFAULT '1' COMMENT '类型：1练习，2考试',
  `score` int NOT NULL DEFAULT '0' COMMENT '得分',
  `total_score` int NOT NULL DEFAULT '0' COMMENT '总分',
  `passed` tinyint DEFAULT '0' COMMENT '是否通过：0否，1是；NULL=含主观题待人工批阅，结果未定',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '批阅状态：0作答中，1已出分（无需人工批阅），2待批阅，3已批阅',
  `reviewer_id` bigint DEFAULT NULL COMMENT '批阅人id（只有经过人工批阅的记录才有）',
  `review_time` datetime DEFAULT NULL COMMENT '批阅完成时间',
  `duration` int NOT NULL DEFAULT '0' COMMENT '作答时长（秒）',
  `commit_time` datetime DEFAULT NULL COMMENT '交卷时间',
  `active_flag` bigint GENERATED ALWAYS AS (IF(`commit_time` IS NULL, 0, NULL)) STORED COMMENT '未交卷恒为0、已交卷为NULL：用于唯一约束「每人每小节每类型最多一条未交卷」（NULL 在唯一索引里互不相等，故已交卷的任意多条都不冲突）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `uk_active_record` (`user_id`,`section_id`,`exam_type`,`active_flag`) USING BTREE,
  KEY `idx_user_commit` (`user_id`,`commit_time`) USING BTREE,
  KEY `idx_section` (`section_id`) USING BTREE,
  KEY `idx_status_commit` (`status`,`commit_time`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='考试/练习记录表';

-- 表：exam_record_detail
-- 结构：tj_exam.exam_record_detail
-- 作答明细：一条记录对应多道题的作答，用于「考试详情」回显每题的对错与得分。
DROP TABLE IF EXISTS `exam_record_detail`;
CREATE TABLE IF NOT EXISTS `exam_record_detail` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键id',
  `record_id` bigint NOT NULL COMMENT '考试记录id',
  `question_id` bigint NOT NULL COMMENT '题目id',
  `question_name` varchar(512) DEFAULT NULL COMMENT '题干（冗余，详情页直接展示）',
  `question_type` tinyint DEFAULT NULL COMMENT '题目类型，1单选 2多选 3不定向 4判断 5主观',
  `options` json DEFAULT NULL COMMENT '选项快照，json数组',
  `answer` varchar(2000) DEFAULT NULL COMMENT '用户答案，多选逗号分隔；主观题为作答原文',
  `correct_answer` varchar(512) DEFAULT NULL COMMENT '正确答案，多选逗号分隔',
  `analysis` varchar(1024) DEFAULT NULL COMMENT '答案解析快照',
  `score` int NOT NULL DEFAULT '0' COMMENT '本题得分',
  `max_score` int NOT NULL DEFAULT '0' COMMENT '本题满分快照（人工批阅时校验给分上限）',
  `is_correct` tinyint DEFAULT '0' COMMENT '是否正确：0否，1是；NULL=主观题待人工批阅',
  `review_comment` varchar(500) DEFAULT NULL COMMENT '批阅评语（仅主观题）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`) USING BTREE,
  KEY `idx_record` (`record_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='考试作答明细表';

-- 表：undo_log
-- 结构：tj_exam.undo_log
DROP TABLE IF EXISTS `undo_log`;
CREATE TABLE IF NOT EXISTS `undo_log` (
  `branch_id` bigint NOT NULL COMMENT 'branch transaction id',
  `xid` varchar(100) CHARACTER SET utf8mb3 COLLATE utf8_general_ci NOT NULL COMMENT 'global transaction id',
  `context` varchar(128) CHARACTER SET utf8mb3 COLLATE utf8_general_ci NOT NULL COMMENT 'undo_log context,such as serialization',
  `rollback_info` longblob NOT NULL COMMENT 'rollback info',
  `log_status` int NOT NULL COMMENT '0:normal status,1:defense status',
  `log_created` datetime(6) NOT NULL COMMENT 'create datetime',
  `log_modified` datetime(6) NOT NULL COMMENT 'modify datetime',
  UNIQUE KEY `ux_undo_log` (`xid`,`branch_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb3 ROW_FORMAT=COMPACT COMMENT='AT transaction mode undo table';

-- 初始化数据：tj_exam.undo_log
DELETE FROM `undo_log`;

-- ============================================================================
-- 数据库：tj_media
-- 内容：文件与媒资
-- ============================================================================
