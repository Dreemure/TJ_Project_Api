-- ============================================================================
-- 数据库：tj_data
-- 内容：数据服务预留库，当前没有业务表
-- 本文件是 V1 基线：由 db/schema.sql 机械拆出（去掉 DROP/CREATE DATABASE 与 USE），
-- 只在空库上执行一次；已有库由 baseline-on-migrate 标记到 V1 后跳过。
-- ============================================================================
SET NAMES utf8mb4;


-- 本库没有物理表：报表视图 today_metrics / dashboard_daily / dashboard_course_totals
-- 由 db/migrations/003、004 引入，跨 5 个业务库且需 DEFINER 权限，暂不纳入本基线。
