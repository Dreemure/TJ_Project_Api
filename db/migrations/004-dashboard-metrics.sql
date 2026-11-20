CREATE OR REPLACE SQL SECURITY DEFINER VIEW tj_data.dashboard_daily AS
WITH RECURSIVE days AS (
    SELECT DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR) - INTERVAL 14 DAY AS report_day
    UNION ALL
    SELECT report_day + INTERVAL 1 DAY FROM days
    WHERE report_day < DATE(UTC_TIMESTAMP() + INTERVAL 8 HOUR)
),
boundaries AS (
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

CREATE OR REPLACE SQL SECURITY DEFINER VIEW tj_data.dashboard_course_totals AS
WITH sales AS (
    SELECT d.course_id, SUM(d.real_pay_amount) AS paid_amount_cents
    FROM tj_trade.order_detail d
    JOIN tj_trade.`order` o ON o.id = d.order_id AND o.deleted = 0
    WHERE d.status IN (2, 4) AND COALESCE(d.refund_status, 0) <> 5
    GROUP BY d.course_id
),
enrollments AS (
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
