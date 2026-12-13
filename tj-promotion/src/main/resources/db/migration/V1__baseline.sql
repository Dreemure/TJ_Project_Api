-- 由 scripts/generate-flyway-baselines.mjs 从 db/schema.sql 生成，请勿手改。
-- 源库：tj_promotion
-- 修改表结构时：先改 db/schema.sql，再运行脚本重新生成；已有库的增量另加 V2__*.sql。

USE `tj_promotion`;

-- 表：undo_log
-- 结构：tj_promotion.undo_log
-- 订单创建与同步优惠券核销使用 Seata AT，回滚信息必须写在促销业务库本身。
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

-- 表：coupon
-- 结构：tj_promotion.coupon
DROP TABLE IF EXISTS `coupon`;
CREATE TABLE IF NOT EXISTS `coupon` (
  `id` bigint NOT NULL COMMENT '优惠券id',
  `name` varchar(64) DEFAULT NULL COMMENT '优惠券名称，可以和活动名称保持一致',
  `type` int DEFAULT NULL COMMENT '优惠券类型，1：普通券。目前就一种，保留字段',
  `discount_type` tinyint DEFAULT NULL COMMENT '折扣类型，1：满减，2：每满减，3：折扣，4：无门槛',
  `specific` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否限定作用范围，false：不限定，true：限定。默认false',
  `discount_value` int DEFAULT NULL COMMENT '折扣值，如果是满减则存满减金额，如果是折扣，则存折扣率，8折就是存80',
  `threshold_amount` int DEFAULT NULL COMMENT '使用门槛，0：表示无门槛，其他值：最低消费金额',
  `max_discount_amount` int DEFAULT NULL COMMENT '最高优惠金额，满减最大，0：表示没有限制，不为0，则表示该券有金额的限制',
  `obtain_way` tinyint DEFAULT NULL COMMENT '获取方式：1：手动领取，2：兑换码',
  `issue_begin_time` datetime DEFAULT NULL COMMENT '开始发放时间',
  `issue_end_time` datetime DEFAULT NULL COMMENT '结束发放时间',
  `term_days` int DEFAULT NULL COMMENT '优惠券有效期天数，0：表示有效期是指定有效期的',
  `term_begin_time` datetime DEFAULT NULL COMMENT '优惠券有效期开始时间',
  `term_end_time` datetime DEFAULT NULL COMMENT '优惠券有效期结束时间',
  `status` tinyint DEFAULT NULL COMMENT '优惠券配置状态，1：待发放，2：未开始   3：进行中，4：已结束，5：暂停',
  `total_num` int DEFAULT NULL COMMENT '总数量，不超过5000',
  `issue_num` int DEFAULT NULL COMMENT '已发行数量，用于判断是否超发',
  `used_num` int DEFAULT NULL COMMENT '已使用数量',
  `user_limit` int DEFAULT NULL COMMENT '每个人限领的数量，默认1',
  `ext_param` varchar(255) DEFAULT NULL COMMENT '拓展参数字段，保留字段',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `creater` bigint DEFAULT NULL COMMENT '创建人',
  `updater` bigint DEFAULT NULL COMMENT '更新人',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='优惠券的规则信息';

-- 表：coupon_scope
-- 结构：tj_promotion.coupon_scope
DROP TABLE IF EXISTS `coupon_scope`;
CREATE TABLE IF NOT EXISTS `coupon_scope` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `type` int DEFAULT NULL COMMENT '范围限定类型：1-分类，2-课程，等等',
  `coupon_id` bigint DEFAULT NULL COMMENT '优惠券id',
  `biz_id` bigint DEFAULT NULL COMMENT '优惠券作用范围的业务id，例如分类id、课程id',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='优惠券作用范围信息';

-- 表：exchange_code
-- 结构：tj_promotion.exchange_code
DROP TABLE IF EXISTS `exchange_code`;
CREATE TABLE IF NOT EXISTS `exchange_code` (
  `id` int NOT NULL COMMENT '兑换码id',
  `code` varchar(64) DEFAULT NULL COMMENT '兑换码',
  `status` tinyint DEFAULT NULL COMMENT '兑换码状态， 1：待兑换，2：已兑换，3：兑换活动已结束',
  `user_id` bigint DEFAULT NULL COMMENT '兑换人',
  `type` int DEFAULT NULL COMMENT '兑换类型，1：优惠券，以后再添加其它类型',
  `exchange_target_id` bigint DEFAULT NULL COMMENT '兑换码目标id，例如兑换优惠券，该id则是优惠券的配置id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `expired_time` datetime DEFAULT NULL COMMENT '兑换码过期时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='兑换码';

-- 表：user_coupon
-- 结构：tj_promotion.user_coupon
DROP TABLE IF EXISTS `user_coupon`;
CREATE TABLE IF NOT EXISTS `user_coupon` (
  `id` bigint NOT NULL COMMENT '用户券id',
  `user_id` bigint DEFAULT NULL COMMENT '优惠券的拥有者',
  `coupon_id` bigint DEFAULT NULL COMMENT '优惠券模板id',
  `term_begin_time` datetime DEFAULT NULL COMMENT '优惠券有效期开始时间',
  `term_end_time` datetime DEFAULT NULL COMMENT '优惠券有效期结束时间',
  `used_time` datetime DEFAULT NULL COMMENT '优惠券使用时间（核销时间）',
  `status` tinyint DEFAULT NULL COMMENT '优惠券状态，1：未使用，2：已使用，3：已失效',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`) USING BTREE,
  UNIQUE KEY `uk_user_coupon_user_coupon` (`user_id`,`coupon_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户领取优惠券的记录，是真正使用的优惠券信息';

-- ============================================================================
-- 数据库：tj_remark
-- 内容：点赞与收藏记录
-- ============================================================================
USE `tj_promotion`;
CREATE TABLE IF NOT EXISTS `tj_promotion`.`outbox_event` LIKE `tj_pay`.`outbox_event`;
CREATE TABLE IF NOT EXISTS `tj_promotion`.`processed_event` LIKE `tj_pay`.`processed_event`;
CREATE TABLE IF NOT EXISTS `tj_promotion`.`outbox_dead_letter` LIKE `tj_pay`.`outbox_dead_letter`;
CREATE TABLE IF NOT EXISTS `tj_promotion`.`outbox_dead_letter_archive` LIKE `tj_pay`.`outbox_dead_letter_archive`;
