-- 由 scripts/generate-flyway-baselines.mjs 从 db/schema.sql 生成，请勿手改。
-- 源库：tj_learning
-- 修改表结构时：先改 db/schema.sql，再运行脚本重新生成；已有库的增量另加 V2__*.sql。

USE `tj_learning`;

-- 表：mq_consume_record
-- 结构：tj_learning.mq_consume_record
-- 学习服务按消费组和事件唯一键记录已处理消息，RabbitMQ 重投时直接跳过。
CREATE TABLE IF NOT EXISTS `mq_consume_record` (
  `consumer_group` varchar(64) NOT NULL COMMENT '消费组标识',
  `event_id` varchar(128) NOT NULL COMMENT '业务事件唯一键',
  `event_type` varchar(32) NOT NULL COMMENT '事件类型',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次处理时间',
  PRIMARY KEY (`consumer_group`,`event_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='学习服务消息消费去重记录';

-- 表：processed_event
-- 结构：tj_learning.processed_event
-- 消费端幂等标记：event_id 形如 learning/order.pay/<outboxEventId>，outbox 重投时据此跳过。
CREATE TABLE IF NOT EXISTS `processed_event` (
  `event_id`     varchar(64) NOT NULL COMMENT '幂等键：<service>/<eventType>/<outboxEventId>',
  `processed_at` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次消费时间',
  PRIMARY KEY (`event_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='已消费事件（幂等）';

-- 表：interaction_question
-- 结构：tj_learning.interaction_question
DROP TABLE IF EXISTS `interaction_question`;
CREATE TABLE IF NOT EXISTS `interaction_question` (
  `id` bigint NOT NULL COMMENT '主键，互动问题的id',
  `title` varchar(255) DEFAULT NULL COMMENT '互动问题的标题',
  `description` text COMMENT '问题描述信息',
  `course_id` bigint DEFAULT NULL COMMENT '所属课程id',
  `chapter_id` bigint DEFAULT NULL COMMENT '所属课程章id',
  `section_id` bigint DEFAULT NULL COMMENT '所属课程节id',
  `user_id` bigint DEFAULT NULL COMMENT '提问学员id',
  `latest_answer_id` bigint DEFAULT NULL COMMENT '最新的一个回答的id',
  `answer_times` int DEFAULT NULL COMMENT '问题下的回答数量',
  `anonymity` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否匿名，默认false',
  `hidden` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否被隐藏，默认false',
  `status` tinyint DEFAULT NULL COMMENT '管理端问题状态：0-未查看，1-已查看',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提问时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='互动提问的问题表';

-- 表：interaction_reply
-- 结构：tj_learning.interaction_reply
DROP TABLE IF EXISTS `interaction_reply`;
CREATE TABLE IF NOT EXISTS `interaction_reply` (
  `id` bigint NOT NULL COMMENT '互动问题的回答id',
  `question_id` bigint DEFAULT NULL COMMENT '互动问题问题id',
  `answer_id` bigint DEFAULT NULL COMMENT '回复的上级回答id',
  `user_id` bigint DEFAULT NULL COMMENT '回答者id',
  `content` text COMMENT '回答内容',
  `target_user_id` bigint DEFAULT NULL COMMENT '回复的目标用户id',
  `target_reply_id` bigint DEFAULT NULL COMMENT '回复的目标回复id',
  `reply_times` int DEFAULT NULL COMMENT '评论数量',
  `liked_times` int DEFAULT NULL COMMENT '点赞数量',
  `hidden` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否被隐藏，默认false',
  `anonymity` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否匿名，默认false',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='互动问题的回答或评论';

-- 表：learning_lesson
-- 结构：tj_learning.learning_lesson
DROP TABLE IF EXISTS `learning_lesson`;
CREATE TABLE IF NOT EXISTS `learning_lesson` (
  `id` bigint NOT NULL COMMENT '主键',
  `user_id` bigint DEFAULT NULL COMMENT '学员id',
  `course_id` bigint DEFAULT NULL COMMENT '课程id',
  `status` tinyint DEFAULT NULL COMMENT '课程状态，0-未学习，1-学习中，2-已学完，3-已失效',
  `week_freq` int DEFAULT NULL COMMENT '每周学习频率，每周3天，每天2节，则频率为6',
  `plan_status` tinyint DEFAULT NULL COMMENT '学习计划状态，0-没有计划，1-计划进行中',
  `learned_sections` int DEFAULT NULL COMMENT '已学习小节数量',
  `latest_section_id` bigint DEFAULT NULL COMMENT '最近一次学习的小节id',
  `latest_learn_time` datetime DEFAULT NULL COMMENT '最近一次学习的时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `expire_time` datetime DEFAULT NULL COMMENT '过期时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `uk_user_course` (`user_id`,`course_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='学生课程表';

-- 表：learning_record
-- 结构：tj_learning.learning_record
DROP TABLE IF EXISTS `learning_record`;
CREATE TABLE IF NOT EXISTS `learning_record` (
  `id` bigint NOT NULL COMMENT '学习记录的id',
  `lesson_id` bigint DEFAULT NULL COMMENT '对应课表的id',
  `section_id` bigint DEFAULT NULL COMMENT '对应小节的id',
  `user_id` bigint DEFAULT NULL COMMENT '用户id',
  `moment` int DEFAULT NULL COMMENT '视频的当前观看时间点，单位秒',
  `finished` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否完成学习，默认false',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '第一次观看时间',
  `finish_time` datetime DEFAULT NULL COMMENT '完成学习的时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间（最近一次观看时间）',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='学习记录表';

-- 表：note
-- 结构：tj_learning.note
DROP TABLE IF EXISTS `note`;
CREATE TABLE IF NOT EXISTS `note` (
  `id` bigint NOT NULL COMMENT '笔记id',
  `user_id` bigint DEFAULT NULL COMMENT '用户id',
  `course_id` bigint DEFAULT NULL COMMENT '课程id',
  `chapter_id` bigint DEFAULT NULL COMMENT '章id',
  `section_id` bigint DEFAULT NULL COMMENT '小节id',
  `note_moment` int DEFAULT NULL COMMENT '记录笔记时的视频播放时间，单位秒',
  `content` text COMMENT '笔记内容',
  `is_private` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否是隐私笔记，默认false',
  `hidden` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否被折叠（隐藏）默认false',
  `hidden_reason` varchar(255) DEFAULT NULL COMMENT '被隐藏的原因',
  `author_id` bigint DEFAULT NULL COMMENT '笔记作者id',
  `gathered_note_id` bigint DEFAULT NULL COMMENT '被采集笔记的id',
  `is_gathered` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否是采集他人的笔记，默认false',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='笔记表';

-- 表：note_user
-- 结构：tj_learning.note_user
DROP TABLE IF EXISTS `note_user`;
CREATE TABLE IF NOT EXISTS `note_user` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `note_id` bigint DEFAULT NULL COMMENT '引用的笔记id',
  `user_id` bigint DEFAULT NULL COMMENT '引用者id',
  `is_gathered` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否是采集他人的笔记，默认false',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='笔记采集关系表（谁采集了哪篇笔记）';

-- 表：points_board
-- 结构：tj_learning.points_board
DROP TABLE IF EXISTS `points_board`;
CREATE TABLE IF NOT EXISTS `points_board` (
  `id` bigint NOT NULL COMMENT '榜单id',
  `user_id` bigint DEFAULT NULL COMMENT '学生id',
  `points` int DEFAULT NULL COMMENT '积分值',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='学霸天梯榜';

-- 表：points_board_season
-- 结构：tj_learning.points_board_season
DROP TABLE IF EXISTS `points_board_season`;
CREATE TABLE IF NOT EXISTS `points_board_season` (
  `id` int NOT NULL AUTO_INCREMENT COMMENT '自增长id，season标示',
  `name` varchar(64) DEFAULT NULL COMMENT '赛季名称，例如：第1赛季',
  `begin_time` date DEFAULT NULL COMMENT '赛季开始时间',
  `end_time` date DEFAULT NULL COMMENT '赛季结束时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='学霸天梯榜赛季表';

-- 表：points_record
-- 结构：tj_learning.points_record
DROP TABLE IF EXISTS `points_record`;
CREATE TABLE IF NOT EXISTS `points_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '积分记录表id',
  `user_id` bigint DEFAULT NULL COMMENT '用户id',
  `type` tinyint DEFAULT NULL COMMENT '积分方式：1-课程学习，2-每日签到，3-课程问答， 4-课程笔记，5-课程评价',
  `points` int DEFAULT NULL COMMENT '积分值',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='学习积分记录，每个月底清零';

-- ============================================================================
-- 数据库：tj_promotion
-- 内容：优惠券、优惠券范围、兑换码与用户优惠券
-- ============================================================================
