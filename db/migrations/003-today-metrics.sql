-- 汇总管理端今日数据。数据服务通过 DEFINER 视图读取结果，无需访问各业务库的明细表。
-- 统计窗口从北京时间零点开始，订单金额以分为单位，访问量取已刷入数据库的增量。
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
