-- =============================================================================
-- V2：旧库升级（2026-12-13）—— tj_data
-- =============================================================================
-- 背景：V1__baseline.sql 已冻结。执行过 V1 的旧库在 flyway_schema_history 里
--       只有 baseline 记录，Flyway 不会重跑 V1，因此旧库缺少本轮新增的结构。
-- 作用：重建报表视图 today_metrics / dashboard_daily / dashboard_course_totals
--       （原 003-today-metrics.sql、004-dashboard-metrics.sql）。
-- 约束：CREATE OR REPLACE VIEW 幂等；视图依赖 tj_course / tj_trade / tj_user /
--       tj_auth / tj_learning 的表，旧库这些表已存在。
--       后续结构变更一律追加 V3+，不要修改本文件或 V1。
-- =============================================================================
USE `tj_data`;

CREATE OR REPLACE SQL SECURITY DEFINER VIEW tj_data.today_metrics AS
WITH day_boundary AS (
    SELECT TIMESTAMPADD(
        SECOND, TIMESTAMPDIFF(SECOND, UTC_TIMESTAMP(), CURRENT_TIMESTAMP()),
        DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR) - INTERVAL 8 HOUR
    ) AS day_start
)
SELECT
    (SELECT COALESCE(SUM(delta), 0)
     FROM tj_course.course_view_flush_log
     WHERE created_time >= day_start
       AND created_time < day_start + INTERVAL 1 DAY) AS visit_count,
    (SELECT COALESCE(SUM(total_amount), 0)
     FROM tj_trade.`order`
     WHERE deleted = 0 AND create_time >= day_start
       AND create_time < day_start + INTERVAL 1 DAY) AS order_amount_cents,
    (SELECT COUNT(*)
     FROM tj_trade.`order`
     WHERE deleted = 0 AND create_time >= day_start
       AND create_time < day_start + INTERVAL 1 DAY) AS order_count,
    (SELECT COUNT(*)
     FROM tj_user.`user`
     WHERE type = 2 AND create_time >= day_start
       AND create_time < day_start + INTERVAL 1 DAY) AS new_student_count
FROM day_boundary;

CREATE OR REPLACE SQL SECURITY DEFINER VIEW tj_data.dashboard_daily AS
WITH RECURSIVE days AS (
    SELECT DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR) - INTERVAL 14 DAY AS report_day
    UNION ALL
    SELECT report_day + INTERVAL 1 DAY FROM days
    WHERE report_day < DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR)
),
boundaries AS (
    -- 将北京时间零点转换到当前 MySQL 会话时区，与业务表的时间字段比较。
    SELECT report_day,
           TIMESTAMPADD(SECOND, TIMESTAMPDIFF(SECOND, UTC_TIMESTAMP(), CURRENT_TIMESTAMP()),
                        report_day - INTERVAL 8 HOUR) AS start_time
    FROM days
),
orders AS (
    SELECT b.report_day, COUNT(*) AS order_count, SUM(o.total_amount) AS order_amount_cents
    FROM boundaries b
    JOIN tj_trade.`order` o ON o.deleted = 0
        AND o.create_time >= b.start_time AND o.create_time < b.start_time + INTERVAL 1 DAY
    GROUP BY b.report_day
)
SELECT b.report_day,
    (SELECT COALESCE(SUM(v.delta), 0) FROM tj_course.course_view_flush_log v
     WHERE v.created_time >= b.start_time AND v.created_time < b.start_time + INTERVAL 1 DAY) AS visits,
    COALESCE(o.order_amount_cents, 0) AS order_amount_cents,
    COALESCE(o.order_count, 0) AS order_count,
    (SELECT COUNT(*) FROM tj_user.`user` u WHERE u.type = 2
       AND u.create_time >= b.start_time AND u.create_time < b.start_time + INTERVAL 1 DAY) AS new_students,
    (SELECT COUNT(*) FROM tj_user.`user` u WHERE u.type = 2
       AND u.create_time < b.start_time + INTERVAL 1 DAY) AS total_students,
    (SELECT COUNT(DISTINCT r.user_id) FROM tj_auth.login_record r
     JOIN tj_user.`user` u ON u.id = r.user_id AND u.type = 2
     WHERE r.login_time >= b.start_time AND r.login_time < b.start_time + INTERVAL 1 DAY) AS student_logins,
    (SELECT COUNT(*) FROM tj_trade.`order` p WHERE p.deleted = 0 AND p.status IN (2, 4)
       AND p.pay_time >= b.start_time AND p.pay_time < b.start_time + INTERVAL 1 DAY) AS purchases
FROM boundaries b
LEFT JOIN orders o ON o.report_day = b.report_day;

-- 工作台课程排行。分别统计有效订单的实付金额和每门课程的去重学员数。
CREATE OR REPLACE SQL SECURITY DEFINER VIEW tj_data.dashboard_course_totals AS
WITH sales AS (
    SELECT d.course_id, SUM(d.real_pay_amount) AS paid_amount_cents
    FROM tj_trade.order_detail d
    JOIN tj_trade.`order` o ON o.id = d.order_id AND o.deleted = 0
    WHERE d.status IN (2, 4) AND COALESCE(d.refund_status, 0) <> 5
    GROUP BY d.course_id
),
enrollments AS (
    -- 同一学员可能同时有课表和订单，用 UNION 按课程与学员去重。
    SELECT course_id, user_id FROM tj_learning.learning_lesson
    WHERE user_id IS NOT NULL AND course_id IS NOT NULL
    UNION
    SELECT d.course_id, d.user_id
    FROM tj_trade.order_detail d
    JOIN tj_trade.`order` o ON o.id = d.order_id AND o.deleted = 0
    WHERE d.status IN (2, 4, 5) AND COALESCE(d.refund_status, 0) <> 5
),
students AS (
    SELECT course_id, COUNT(*) AS student_count FROM enrollments GROUP BY course_id
)
SELECT c.id AS course_id, c.name, cat.name AS category,
       COALESCE(s.student_count, 0) AS student_count,
       COALESCE(p.paid_amount_cents, 0) AS paid_amount_cents
FROM tj_course.course c
LEFT JOIN tj_course.category cat ON cat.id = c.second_cate_id AND cat.deleted = 0
LEFT JOIN students s ON s.course_id = c.id
LEFT JOIN sales p ON p.course_id = c.id
WHERE c.deleted = 0;
