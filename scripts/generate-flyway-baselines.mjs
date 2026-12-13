#!/usr/bin/env node
// =============================================================================
// 从 db/schema.sql 生成各服务的 Flyway V1 基线。
//
// 为什么要有这个脚本：
//   db/schema.sql 是新库初始化的唯一事实来源（docker-entrypoint / 手工导入）；
//   Flyway 的 V1__baseline.sql 必须与它逐字节等价，否则空库走 Flyway 与走
//   schema.sql 会得到两套结构。手工同步迟早会漂，所以这里只做一件事：
//   按库切分 schema.sql，写到各服务的 src/main/resources/db/migration/V1__baseline.sql。
//
// 用法：
//   node scripts/generate-flyway-baselines.mjs          # 生成/覆盖
//   node scripts/generate-flyway-baselines.mjs --check  # 只检查，有漂移退出 1
// =============================================================================

import { existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const SCHEMA_FILE = join(repoRoot, 'db', 'schema.sql');

/** 数据库 → 服务模块（V1 落点）。 */
const SERVICE_BY_DB = {
  tj_aigc: 'tj-aigc',
  tj_auth: 'tj-auth',
  tj_course: 'tj-course',
  tj_data: 'tj-data',
  tj_exam: 'tj-exam',
  tj_learning: 'tj-learning',
  tj_media: 'tj-media',
  tj_message: 'tj-message/message-service',
  tj_pay: 'tj-pay/pay-service',
  tj_promotion: 'tj-promotion',
  tj_remark: 'tj-remark',
  tj_search: 'tj-search',
  tj_trade: 'tj-trade',
  tj_user: 'tj-user',
};

const HEADER = (db) => `-- 由 scripts/generate-flyway-baselines.mjs 从 db/schema.sql 生成，请勿手改。
-- 源库：${db}
-- 修改表结构时：先改 db/schema.sql，再运行脚本重新生成；已有库的增量另加 V2__*.sql。
`;

function splitSchema(text) {
  const lines = text.split(/\r?\n/);
  const buckets = new Map();
  let current = null;
  for (const line of lines) {
    if (/^(DROP DATABASE|CREATE DATABASE)/.test(line)) continue; // 库由部署层创建；基线不碰其它库
    const use = line.match(/^USE `([a-zA-Z0-9_]+)`;/);
    if (use) {
      current = use[1];
      if (!buckets.has(current)) buckets.set(current, []);
      buckets.get(current).push(line);
      continue;
    }
    if (!current) continue; // 文件头注释
    buckets.get(current).push(line);
  }
  return buckets;
}

function render(db, lines) {
  const body = lines.join('\n').replace(/\n{3,}/g, '\n\n').trimEnd();
  return `${HEADER(db)}\n${body}\n`;
}

const check = process.argv.includes('--check');
if (!existsSync(SCHEMA_FILE)) {
  console.error(`缺少 ${SCHEMA_FILE}`);
  process.exit(2);
}

const text = readFileSync(SCHEMA_FILE, 'utf8');
const buckets = splitSchema(text);
const expected = new Map();
for (const [db, lines] of buckets) {
  const service = SERVICE_BY_DB[db];
  if (!service) {
    console.error(`schema.sql 里出现未映射的库：${db}（请在 SERVICE_BY_DB 里补服务路径）`);
    process.exit(2);
  }
  expected.set(db, { service, content: render(db, lines) });
}

const missingDbs = Object.keys(SERVICE_BY_DB).filter((db) => !buckets.has(db));
if (missingDbs.length > 0) {
  console.error(`schema.sql 缺少这些库的 DDL：${missingDbs.join(', ')}`);
  process.exit(2);
}

let drift = 0;
for (const [db, { service, content }] of expected) {
  const file = join(repoRoot, service, 'src', 'main', 'resources', 'db', 'migration', 'V1__baseline.sql');
  if (check) {
    const actual = existsSync(file) ? readFileSync(file, 'utf8').replace(/\r\n/g, '\n') : null;
    if (actual !== content) {
      console.error(`[drift] ${file.replace(repoRoot + '\\', '')} 与 db/schema.sql 不一致`);
      drift++;
    }
  } else {
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, content, 'utf8');
    console.log(`[write] ${file.replace(repoRoot + '\\', '')}`);
  }
}

if (check) {
  if (drift > 0) {
    console.error(`\n共 ${drift} 个 V1 基线漂移：先改 db/schema.sql，再运行 node scripts/generate-flyway-baselines.mjs`);
    process.exit(1);
  }
  console.log('Flyway V1 基线与 db/schema.sql 一致。');
}
