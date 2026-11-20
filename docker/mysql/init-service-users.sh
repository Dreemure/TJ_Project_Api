#!/bin/sh
set -eu

MYSQL_HOST="${TJ_MYSQL_HOST:-tj-mysql}"
MYSQL_PORT="${TJ_MYSQL_PORT:-3306}"
MYSQL_ADMIN_USER="${TJ_MYSQL_ADMIN_USER:-root}"
MYSQL_ADMIN_PASSWORD="${TJ_MYSQL_ROOT_PASSWORD:?TJ_MYSQL_ROOT_PASSWORD 未配置}"

run_sql_file() {
  MYSQL_PWD="$MYSQL_ADMIN_PASSWORD" mysql \
    --protocol=tcp --host="$MYSQL_HOST" --port="$MYSQL_PORT" \
    --user="$MYSQL_ADMIN_USER" --default-character-set=utf8mb4 < "$1"
}

run_sql_file "/scripts/001-course-evaluation-replies.sql"
run_sql_file "/scripts/002-order-course-names.sql"
run_sql_file "/scripts/003-today-metrics.sql"
run_sql_file "/scripts/004-dashboard-metrics.sql"

# 服务名与数据库名一一对应；gateway-service 不拥有业务数据库。
SERVICES="
auth
user
course
data
exam
learning
media
message
pay
trade
search
remark
promotion
aigc
"

run_sql() {
  mysql \
    --protocol=tcp \
    --host="$MYSQL_HOST" \
    --port="$MYSQL_PORT" \
    --user="$MYSQL_ADMIN_USER" \
    --password="$MYSQL_ADMIN_PASSWORD" \
    --batch \
    --skip-column-names \
    --execute="$1"
}

for service in $SERVICES; do
  upper=$(printf '%s' "$service" | tr '[:lower:]' '[:upper:]')
  password_var="TJ_${upper}_DB_PASSWORD"
  password=$(printenv "$password_var" || true)
  if [ -z "$password" ]; then
    echo "缺少数据库密码环境变量：$password_var" >&2
    exit 1
  fi

  account="tj_${service}"
  database="tj_${service}"
  run_sql "
CREATE USER IF NOT EXISTS '${account}'@'%' IDENTIFIED BY '${password}';
ALTER USER '${account}'@'%' IDENTIFIED BY '${password}';
GRANT SELECT, INSERT, UPDATE, DELETE ON \`${database}\`.* TO '${account}'@'%';
"

  # 学习服务的积分榜会按周期创建、归档和删除自己的表，因此只额外放开该库 DDL。
  if [ "$service" = "learning" ]; then
    run_sql "
GRANT CREATE, ALTER, DROP, INDEX, REFERENCES ON \`${database}\`.* TO '${account}'@'%';
"
  fi
done

run_sql "FLUSH PRIVILEGES;"
echo "数据库最小权限账号初始化完成。"
