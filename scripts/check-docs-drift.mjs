#!/usr/bin/env node
// =============================================================================
// 文档对账（轻量版）：只输出差异，不改任何文件。
//
// 为什么要有这个脚本：
//   db/schema.sql 是表结构的唯一事实来源，db/ER/*.dbml 是照着它画/维护的 ER 图；
//   openapi/tj-api.openapi.json 是从集群里的 Springdoc 导出的接口清单，Controller
//   才是接口的事实来源。这几份东西靠人工同步，改了一边忘另一边时构建不会报错，
//   只会在联调、评审或对外发布文档时才暴露。这里把两个最容易漏的同步点做成一次
//   只读检查：
//
//   a) 数据模型：db/schema.sql 的 CREATE TABLE（表名、列名、列数）↔ db/ER/*.dbml
//      的 Table/columns，按「库.表」对齐。只比较 schema.sql 里声明过的库：DBML 里
//      nacos、seata 库的表来自 db/nacos-seata.sql，不属于 schema.sql，跳过；
//      由 schema.sql 里 CREATE VIEW 建出来的视图不算表。SQL/DBML 注释里提到
//      的表名不参与解析（先剥注释再找语句）。
//
//   b) 接口：各模块 *Controller.java 的 @RequestMapping/@GetMapping 等（HTTP 方法 +
//      路径）↔ openapi/tj-api.openapi.json 的 paths。代码里的路径不带网关前缀，
//      文档里的带（导出器按 docker/nacos/gateway-service.yaml 的 Path=/xxx/** 加
//      前缀，见 scripts/export-openapi.mjs），所以先按服务补前缀再比；路径变量名
//      不同（{id} 与 {courseId}）视为同一个路径。标了 @Hidden 的 Controller/方法
//      Springdoc 本来就不输出，属于有意排除，跳过；注解里用常量拼接、静态解析
//      不出路径的端点也跳过并在摘要里报数，避免制造假差异。
//
// 用法：
//   node scripts/check-docs-drift.mjs                 # 有差异退出 1
//   node scripts/check-docs-drift.mjs --report-only   # 只报告，始终退出 0
//   node scripts/check-docs-drift.mjs --model-only    # 只对账数据模型，跳过接口阶段
//   node scripts/check-docs-drift.mjs --json          # 机器可读（stdout 只有 JSON）
//
// 退出码：0 无差异（或 --report-only）；1 有差异；2 用法/文件解析错误。
// --model-only 是 CI 的硬门禁：只读 db/schema.sql 与 db/ER/*.dbml，不扫 Controller、
// 不读 openapi，所以不受「接口文档还没重新导出」影响，可以安全地卡在 1。
//
// 误报边界：纯静态文本解析，不启动 Spring、不连数据库；只看注解里的字符串字面量
// 路径，@RequestMapping 未写 method 时按全部 HTTP 方法展开。接口/表删了但文档还
// 留着的情况也会报（「文档多」），它们是同一个对账问题的另一半。
// =============================================================================

import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { dirname, join, relative, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');

const SCHEMA_FILE = join(repoRoot, 'db', 'schema.sql');
const ER_DIR = join(repoRoot, 'db', 'ER');
const OPENAPI_FILE = join(repoRoot, 'openapi', 'tj-api.openapi.json');
const GATEWAY_FILE = join(repoRoot, 'docker', 'nacos', 'gateway-service.yaml');

const HTTP_METHODS = ['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD', 'OPTIONS', 'TRACE'];
const HTTP_METHOD_SET = new Set(HTTP_METHODS);
const MAPPING_METHODS = {
  GetMapping: ['GET'],
  PostMapping: ['POST'],
  PutMapping: ['PUT'],
  PatchMapping: ['PATCH'],
  DeleteMapping: ['DELETE'],
};

// SQL 表定义里以这些词开头的条目是约束/索引，不是列。
const SQL_CONSTRAINT_WORDS = new Set([
  'primary', 'unique', 'key', 'index', 'constraint', 'foreign', 'fulltext', 'spatial', 'check',
]);

const rel = (file) => relative(repoRoot, file).split(sep).join('/');
const readText = (file) => readFileSync(file, 'utf8');

function readJson(file) {
  try {
    return JSON.parse(readText(file));
  } catch (error) {
    throw new Error(`${rel(file)} 解析失败：${error.message}`);
  }
}

// ---------------------------------------------------------------------------
// 通用文本工具：跳过引号内容、配平括号、按顶层分隔符切分。
// 这几个仓库里的 SQL / DBML / Java 都是人写的普通文本，不引编译器；先把注释剥掉，
// 再在「引号外」做结构判断，避免把 COMMENT '包含,逗号' 或 note: '含 } 的说明' 切坏。
// ---------------------------------------------------------------------------

/** 从 text[i] 是引号开始，返回配对引号之后的下标（处理 \ 转义和 '' / "" 连写）。 */
function skipQuoted(text, index) {
  const quote = text[index];
  let i = index + 1;
  while (i < text.length) {
    if (text[i] === '\\' && quote !== '`') {
      i += 2;
      continue;
    }
    if (text[i] === quote) {
      if (text[i + 1] === quote) {
        i += 2;
        continue;
      }
      return i + 1;
    }
    i += 1;
  }
  return i;
}

/** 从 text[openIndex]（'(' 或 '{'）开始找配对的右括号，返回其下标；找不到抛错。 */
function readBalanced(text, openIndex) {
  const open = text[openIndex];
  const close = open === '(' ? ')' : '}';
  let depth = 0;
  let i = openIndex;
  while (i < text.length) {
    const ch = text[i];
    if (ch === "'" || ch === '"' || ch === '`') {
      i = skipQuoted(text, i);
      continue;
    }
    if (ch === open) depth += 1;
    else if (ch === close) {
      depth -= 1;
      if (depth === 0) return i;
    }
    i += 1;
  }
  throw new Error(`括号不配平（起点 ${openIndex}）：${text.slice(openIndex, openIndex + 80).replace(/\s+/g, ' ')}`);
}

/** 按顶层逗号切分；括号、方括号、花括号和引号内的逗号不算分隔符。 */
function splitTopLevel(text) {
  const parts = [];
  let start = 0;
  let depth = 0;
  for (let i = 0; i < text.length; i += 1) {
    const ch = text[i];
    if (ch === "'" || ch === '"' || ch === '`') {
      i = skipQuoted(text, i) - 1;
      continue;
    }
    if (ch === '(' || ch === '[' || ch === '{') depth += 1;
    else if (ch === ')' || ch === ']' || ch === '}') depth -= 1;
    else if (ch === ',' && depth === 0) {
      parts.push(text.slice(start, i));
      start = i + 1;
    }
  }
  parts.push(text.slice(start));
  return parts;
}

/** `"tj_user"."user"` / `tj_user.user` / `user` → ['tj_user', 'user']。 */
function splitQualifiedName(name) {
  const parts = [];
  let current = '';
  let quote = null;
  for (const ch of name.trim()) {
    if (quote) {
      if (ch === quote) quote = null;
      else current += ch;
      continue;
    }
    if (ch === '`' || ch === '"') {
      quote = ch;
      continue;
    }
    if (ch === '.') {
      if (current.trim()) parts.push(current.trim());
      current = '';
      continue;
    }
    current += ch;
  }
  if (current.trim()) parts.push(current.trim());
  return parts;
}

const tableKey = (db, table) => `${(db ?? '').toLowerCase()}.${String(table).toLowerCase()}`;
const displayTable = (db, table) => (db ? `${db}.${table}` : table);

/** 去掉 SQL 的 -- 行注释和 /* *\/ 块注释，保留换行，保证后续语句位置不乱。 */
function stripSqlComments(sql) {
  let out = '';
  let i = 0;
  while (i < sql.length) {
    const ch = sql[i];
    if (ch === "'" || ch === '"' || ch === '`') {
      const end = skipQuoted(sql, i);
      out += sql.slice(i, end);
      i = end;
      continue;
    }
    if (ch === '-' && sql[i + 1] === '-') {
      while (i < sql.length && sql[i] !== '\n') i += 1;
      out += '\n';
      continue;
    }
    if (ch === '/' && sql[i + 1] === '*') {
      i += 2;
      while (i < sql.length && !(sql[i] === '*' && sql[i + 1] === '/')) {
        if (sql[i] === '\n') out += '\n';
        i += 1;
      }
      i += 2;
      continue;
    }
    out += ch;
    i += 1;
  }
  return out;
}

/** 去掉 DBML 的 // 行注释和 /* *\/ 块注释。 */
function stripDbmlComments(text) {
  let out = '';
  let i = 0;
  while (i < text.length) {
    const ch = text[i];
    if (ch === "'" || ch === '"' || ch === '`') {
      const end = skipQuoted(text, i);
      out += text.slice(i, end);
      i = end;
      continue;
    }
    if (ch === '/' && text[i + 1] === '/') {
      while (i < text.length && text[i] !== '\n') i += 1;
      out += '\n';
      continue;
    }
    if (ch === '/' && text[i + 1] === '*') {
      i += 2;
      while (i < text.length && !(text[i] === '*' && text[i + 1] === '/')) {
        if (text[i] === '\n') out += '\n';
        i += 1;
      }
      i += 2;
      continue;
    }
    out += ch;
    i += 1;
  }
  return out;
}

/** 去掉 Java 的 // 与 /* *\/ 注释（Javadoc 里的 @GetMapping 示例不能算端点）。 */
function stripJavaComments(code) {
  let out = '';
  let i = 0;
  while (i < code.length) {
    if (code[i] === '"' && code.startsWith('"""', i)) {
      const end = code.indexOf('"""', i + 3);
      const stop = end === -1 ? code.length : end + 3;
      out += code.slice(i, stop);
      i = stop;
      continue;
    }
    if (code[i] === '"' || code[i] === "'") {
      const end = skipQuoted(code, i);
      out += code.slice(i, end);
      i = end;
      continue;
    }
    if (code[i] === '/' && code[i + 1] === '/') {
      while (i < code.length && code[i] !== '\n') i += 1;
      out += '\n';
      continue;
    }
    if (code[i] === '/' && code[i + 1] === '*') {
      i += 2;
      while (i < code.length && !(code[i] === '*' && code[i + 1] === '/')) {
        if (code[i] === '\n') out += '\n';
        i += 1;
      }
      i += 2;
      continue;
    }
    out += code[i];
    i += 1;
  }
  return out;
}

// ---------------------------------------------------------------------------
// a) 数据模型：schema.sql ↔ *.dbml
// ---------------------------------------------------------------------------

const SQL_STATEMENT_RE = new RegExp(
  '\\b(USE|CREATE\\s+TABLE(?:\\s+IF\\s+NOT\\s+EXISTS)?|CREATE\\s+DATABASE(?:\\s+IF\\s+NOT\\s+EXISTS)?)\\s+'
  + '((?:`[^`]+`|"[^"]+"|[\\w$]+)(?:\\s*\\.\\s*(?:`[^`]+`|"[^"]+"|[\\w$]+))?)',
  'gi',
);

/** 表体里的列定义：跳过 PRIMARY KEY / UNIQUE KEY / CONSTRAINT 等约束行。 */
function parseSqlColumns(body) {
  const columns = [];
  for (const part of splitTopLevel(body)) {
    const definition = part.trim();
    if (!definition) continue;
    const match = /^(?:`([^`]+)`|"([^"]+)"|([A-Za-z_$][\w$]*))/.exec(definition);
    if (!match) continue;
    const name = match[1] ?? match[2] ?? match[3];
    const quoted = Boolean(match[1] || match[2]);
    if (!quoted && SQL_CONSTRAINT_WORDS.has(name.toLowerCase())) continue;
    columns.push(name);
  }
  return columns;
}

function parseSchemaSql() {
  if (!existsSync(SCHEMA_FILE)) throw new Error(`缺少 ${rel(SCHEMA_FILE)}`);
  const sql = stripSqlComments(readText(SCHEMA_FILE));
  const tables = new Map();
  const databases = new Set();
  let currentDb = null;
  let match;

  SQL_STATEMENT_RE.lastIndex = 0;
  while ((match = SQL_STATEMENT_RE.exec(sql)) !== null) {
    const keyword = match[1].toUpperCase().replace(/\s+/g, ' ');
    const name = match[2];

    if (keyword === 'USE') {
      currentDb = splitQualifiedName(name).at(-1) ?? null;
      if (currentDb) databases.add(currentDb);
      continue;
    }
    if (keyword.startsWith('CREATE DATABASE')) {
      const db = splitQualifiedName(name).at(-1);
      if (db) databases.add(db);
      continue;
    }

    let cursor = SQL_STATEMENT_RE.lastIndex;
    while (cursor < sql.length && /\s/.test(sql[cursor])) cursor += 1;
    // CREATE TABLE ... LIKE / AS SELECT 没有列定义，不算结构来源。
    if (sql[cursor] !== '(') continue;
    const end = readBalanced(sql, cursor);
    const qualified = splitQualifiedName(name);
    const table = qualified.at(-1);
    const db = qualified.length > 1 ? qualified[0] : currentDb;
    const key = tableKey(db, table);
    if (!tables.has(key)) {
      tables.set(key, { db, table, columns: parseSqlColumns(sql.slice(cursor + 1, end)) });
    }
    SQL_STATEMENT_RE.lastIndex = end + 1;
  }
  return { tables, databases };
}

/** 统计一行里（引号外）花括号的净增量，用来区分列定义和嵌套的 Indexes/checks 块。 */
function braceDelta(line) {
  let delta = 0;
  let quote = null;
  for (let i = 0; i < line.length; i += 1) {
    const ch = line[i];
    if (quote) {
      if (ch === quote) quote = null;
      continue;
    }
    if (ch === "'" || ch === '"' || ch === '`') quote = ch;
    else if (ch === '{') delta += 1;
    else if (ch === '}') delta -= 1;
  }
  return delta;
}

/** 表体里顶层行才算列；Indexes { ... }、checks { ... }、Note: 行跳过。 */
function parseDbmlColumns(body) {
  const columns = [];
  let depth = 0;
  for (const line of body.split('\n')) {
    const trimmed = line.trim();
    const delta = braceDelta(line);
    if (depth === 0 && delta === 0 && trimmed) {
      if (!/^(note|indexes|checks|ref)\b/i.test(trimmed)) {
        const match = /^(?:"([^"]+)"|([A-Za-z_$][\w$]*))\s+\S/.exec(trimmed);
        if (match) columns.push(match[1] ?? match[2]);
      }
    }
    depth = Math.max(0, depth + delta);
  }
  return columns;
}

function parseDbml() {
  if (!existsSync(ER_DIR)) throw new Error(`缺少目录 ${rel(ER_DIR)}`);
  const files = readdirSync(ER_DIR).filter((file) => file.endsWith('.dbml')).sort();
  if (files.length === 0) throw new Error(`${rel(ER_DIR)} 下没有 .dbml 文件`);

  const tables = new Map();
  const duplicates = [];
  const tableRe = /^[ \t]*Table\s+([^\s{\[]+)(?:\s+as\s+[A-Za-z_$][\w$]*)?(?:\s+\[[^\]]*\])?\s*\{/gm;

  for (const file of files) {
    // 该 dbml 里有 note: \'...\' 这种把引号写成反斜杠引号的写法（DBML 严格语法不接受，
    // 但文件现状如此），先还原成普通引号再解析，否则会把后面的花括号算进字符串里。
    const raw = readText(join(ER_DIR, file)).replace(/\\'/g, "'").replace(/\\"/g, '"');
    const text = stripDbmlComments(raw);
    let match;
    tableRe.lastIndex = 0;
    while ((match = tableRe.exec(text)) !== null) {
      const qualified = splitQualifiedName(match[1]);
      const table = qualified.at(-1);
      const db = qualified.length > 1 ? qualified[0] : null;
      const braceIndex = tableRe.lastIndex - 1;
      const end = readBalanced(text, braceIndex);
      const entry = {
        db,
        table,
        columns: parseDbmlColumns(text.slice(braceIndex + 1, end)),
        source: rel(join(ER_DIR, file)),
      };
      const key = tableKey(db, table);
      if (tables.has(key)) duplicates.push(entry);
      else tables.set(key, entry);
      tableRe.lastIndex = end + 1;
    }
  }
  return { tables, duplicates, files };
}

/** 视图不是表：从 schema.sql 的 CREATE [OR REPLACE] ... VIEW 收集名字。 */
function collectViewNames() {
  const names = new Set();
  const viewRe = new RegExp(
    String.raw`CREATE\s+(?:OR\s+REPLACE\s+)?(?:ALGORITHM\s*=\s*\w+\s+)?(?:DEFINER\s*=\s*\S+\s+)?`
    + String.raw`(?:SQL\s+SECURITY\s+(?:DEFINER|INVOKER)\s+)?VIEW\s+([^\s(]+)`,
    'gi',
  );
  const sql = existsSync(SCHEMA_FILE) ? stripSqlComments(readText(SCHEMA_FILE)) : '';
  for (const match of sql.matchAll(viewRe)) {
    const name = splitQualifiedName(match[1]).at(-1);
    if (name) names.add(name.toLowerCase());
  }
  return names;
}

function sortByTable(items) {
  return items.sort((a, b) => displayTable(a.db, a.table).localeCompare(displayTable(b.db, b.table)));
}

function compareModel() {
  const schema = parseSchemaSql();
  const dbml = parseDbml();
  const viewNames = collectViewNames();

  const schemaDatabases = new Set(schema.databases);
  for (const table of schema.tables.values()) if (table.db) schemaDatabases.add(table.db);

  const inScope = [];
  const outOfScope = [];
  const skippedViews = [];
  for (const table of dbml.tables.values()) {
    if (viewNames.has(table.table.toLowerCase())) {
      skippedViews.push({ db: table.db, table: table.table });
      continue;
    }
    if (table.db && !schemaDatabases.has(table.db)) {
      outOfScope.push({ db: table.db, table: table.table, reason: '数据库不在 schema.sql 内' });
      continue;
    }
    inScope.push(table);
  }

  const inScopeKeys = new Set(inScope.map((table) => tableKey(table.db, table.table)));
  const missingInSchema = [];
  const missingInDbml = [];
  const columnCountMismatch = [];
  const columnNameMismatch = [];

  for (const table of inScope) {
    if (!schema.tables.has(tableKey(table.db, table.table))) {
      missingInSchema.push({ db: table.db, table: table.table, columns: table.columns });
    }
  }
  for (const table of schema.tables.values()) {
    if (!inScopeKeys.has(tableKey(table.db, table.table))) {
      missingInDbml.push({ db: table.db, table: table.table, columns: table.columns });
    }
  }

  for (const table of inScope) {
    const schemaTable = schema.tables.get(tableKey(table.db, table.table));
    if (!schemaTable) continue;
    const dbmlSet = new Set(table.columns.map((name) => name.toLowerCase()));
    const schemaSet = new Set(schemaTable.columns.map((name) => name.toLowerCase()));
    const onlySchema = schemaTable.columns.filter((name) => !dbmlSet.has(name.toLowerCase()));
    const onlyDbml = table.columns.filter((name) => !schemaSet.has(name.toLowerCase()));
    const entry = {
      db: table.db,
      table: table.table,
      schemaColumns: schemaTable.columns.length,
      dbmlColumns: table.columns.length,
      onlySchema,
      onlyDbml,
    };
    if (schemaTable.columns.length !== table.columns.length) columnCountMismatch.push(entry);
    else if (onlySchema.length || onlyDbml.length) columnNameMismatch.push(entry);
  }

  return {
    checked: {
      schemaFile: rel(SCHEMA_FILE),
      dbmlFiles: dbml.files.map((file) => rel(join(ER_DIR, file))),
      schemaTables: schema.tables.size,
      schemaColumns: [...schema.tables.values()].reduce((sum, table) => sum + table.columns.length, 0),
      dbmlTables: dbml.tables.size,
      dbmlInScope: inScope.length,
      dbmlColumns: inScope.reduce((sum, table) => sum + table.columns.length, 0),
      skippedViews: skippedViews.length,
      outOfScopeTables: outOfScope.length,
      duplicateTables: dbml.duplicates.map((table) => displayTable(table.db, table.table)),
    },
    skippedViews,
    outOfScope,
    missingInSchema: sortByTable(missingInSchema),
    missingInDbml: sortByTable(missingInDbml),
    columnCountMismatch: sortByTable(columnCountMismatch),
    columnNameMismatch: sortByTable(columnNameMismatch),
  };
}

// ---------------------------------------------------------------------------
// b) 接口：Controller ↔ openapi
// ---------------------------------------------------------------------------

/**
 * 网关前缀 → 服务名。路由写法与 scripts/export-openapi.mjs 读取的是同一份
 * docker/nacos/gateway-service.yaml（导出器只认 uri: lb:// 紧邻 predicates），
 * 这里按路由块解析，容忍属性调换/加注释。
 * 注意 trade-service 同时挂了 /order 和 /trade 两条路由，所以一个服务可能有多个前缀。
 */
function parseGatewayRoutes() {
  if (!existsSync(GATEWAY_FILE)) throw new Error(`缺少 ${rel(GATEWAY_FILE)}`);
  const text = readText(GATEWAY_FILE);
  const routes = [];
  const blocks = text.split(/^[ \t]*-[ \t]+id:/m).slice(1);
  for (const block of blocks) {
    const service = /^[ \t]*uri:\s*lb:\/\/([a-z0-9-]+)/m.exec(block)?.[1];
    const prefix = /Path=(\/[a-z0-9-]+)\/\*\*/.exec(block)?.[1];
    if (service && prefix) routes.push({ service, prefix });
  }
  if (routes.length === 0) {
    throw new Error(`${rel(GATEWAY_FILE)} 里没解析到任何网关路由（Path=/xxx/**）`);
  }
  return routes;
}

/** 找 controller 所属的服务模块：最近一个带 src/main/resources/application.yaml 的目录。 */
function findServiceDir(file) {
  let dir = dirname(file);
  while (dir.startsWith(repoRoot)) {
    if (existsSync(join(dir, 'src', 'main', 'resources', 'application.yaml'))) return dir;
    const parent = dirname(dir);
    if (parent === dir) break;
    dir = parent;
  }
  return null;
}

/** 读 spring.application.name；只认 spring: → application: → 缩进 4 的 name:，避免撞到别的 name。 */
function readApplicationName(file) {
  const lines = readText(file).split(/\r?\n/);
  const springIndex = lines.findIndex((line) => /^spring:\s*$/.test(line));
  if (springIndex !== -1) {
    for (let i = springIndex + 1; i < lines.length; i += 1) {
      const line = lines[i];
      if (/^\S/.test(line) && line.trim()) break;
      if (/^ {2}application:\s*$/.test(line)) {
        for (let k = i + 1; k < lines.length; k += 1) {
          const inner = lines[k];
          if (/^ {0,2}\S/.test(inner) && inner.trim()) break;
          const match = /^\s{4}name:\s*([^\s#]+)/.exec(inner);
          if (match) return match[1];
        }
      }
    }
  }
  const fallback = /^\s{2,}name:\s*([\w.-]+)/m.exec(readText(file));
  return fallback?.[1] ?? null;
}

const WALK_SKIP_DIRS = new Set([
  '.git', '.github', '.idea', '.mvn', '.vscode', 'target', 'node_modules', 'logs',
  'db', 'docker', 'docs', 'k8s', 'openapi', 'scripts',
]);

function findControllerFiles() {
  const files = [];
  const walk = (dir) => {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const full = join(dir, entry.name);
      if (entry.isDirectory()) {
        if (!WALK_SKIP_DIRS.has(entry.name)) walk(full);
      } else if (entry.name.endsWith('Controller.java') && full.includes(`${sep}src${sep}main${sep}java${sep}`)) {
        files.push(full);
      }
    }
  };
  walk(repoRoot);
  return files.sort();
}

/** annotation 参数里按顶层逗号切 key=value；返回每个片段的等号位置（没有则 -1）。 */
function topLevelEquals(text) {
  let depth = 0;
  for (let i = 0; i < text.length; i += 1) {
    const ch = text[i];
    if (ch === "'" || ch === '"' || ch === '`') {
      i = skipQuoted(text, i) - 1;
      continue;
    }
    if (ch === '(' || ch === '[' || ch === '{') depth += 1;
    else if (ch === ')' || ch === ']' || ch === '}') depth -= 1;
    else if (ch === '=' && depth === 0) return i;
  }
  return -1;
}

/** 取字符串字面量；反斜杠转义按 Java 常见写法还原（路径里几乎不会出现）。 */
function extractStringLiterals(text) {
  const values = [];
  const literalRe = /"((?:\\.|[^"\\])*)"/g;
  let match;
  while ((match = literalRe.exec(text)) !== null) {
    values.push(match[1].replace(/\\(.)/g, (_, ch) => (ch === 'n' ? '\n' : ch === 't' ? '\t' : ch)));
  }
  return values;
}

/** 去掉字符串、括号、逗号、空白后还剩内容，说明路径是常量拼接，静态解析不了。 */
function isUnresolvedExpression(text) {
  const stripped = text
    .replace(/"(?:\\.|[^"\\])*"/g, '')
    .replace(/[\s{},]/g, '');
  return stripped.length > 0;
}

/**
 * 解析一个 @XxxMapping 注解参数。
 * 返回 { paths, methods, unresolved }：unresolved 表示写了路径参数但无法静态解析。
 */
function parseMappingAnnotation(kind, args) {
  const paths = [];
  const methods = [];
  let sawPathArgument = false;
  let unresolved = false;
  if (!args.trim()) return { paths: [''], methods: MAPPING_METHODS[kind] ?? HTTP_METHODS, unresolved: false };

  const parts = splitTopLevel(args);
  for (const part of parts) {
    const trimmed = part.trim();
    if (!trimmed) continue;
    const equals = topLevelEquals(trimmed);
    if (equals === -1) {
      // 位置参数就是路径：@GetMapping("/x") 或 @GetMapping({"/x", "/y"})
      sawPathArgument = true;
      if (isUnresolvedExpression(trimmed)) unresolved = true;
      else paths.push(...extractStringLiterals(trimmed));
      continue;
    }
    const key = trimmed.slice(0, equals).trim();
    const value = trimmed.slice(equals + 1).trim();
    if (key === 'value' || key === 'path') {
      sawPathArgument = true;
      if (isUnresolvedExpression(value)) unresolved = true;
      else paths.push(...extractStringLiterals(value));
    } else if (key === 'method') {
      for (const match of value.matchAll(/RequestMethod\.([A-Z]+)/g)) methods.push(match[1]);
    }
  }

  if (unresolved) return { paths: [], methods: [], unresolved: true };
  if (paths.length === 0 && sawPathArgument) return { paths: [], methods: [], unresolved: true };
  return {
    paths: paths.length ? paths : [''],
    methods: methods.length ? methods : (kind === 'RequestMapping' ? HTTP_METHODS : MAPPING_METHODS[kind]),
    unresolved: false,
  };
}

function normalizePath(path) {
  let out = String(path || '/').replace(/\{[^}/]+\}/g, '{}').replace(/\/{2,}/g, '/');
  if (out.length > 1) out = out.replace(/\/+$/, '');
  return out || '/';
}

/** Spring 的路径拼接：base 与子路径之间补/去多余斜杠，空路径得到 '/'。 */
function joinPath(base, sub) {
  const joined = [base, sub].filter((part) => part !== undefined && part !== null && part !== '')
    .map((part) => String(part).trim())
    .join('/');
  let out = `/${joined}`.replace(/\/{2,}/g, '/');
  if (out.length > 1) out = out.replace(/\/+$/, '');
  return out || '/';
}

/**
 * 同一成员上的注解在源码里是连续的（中间可能夹着 @Operation 等其它注解）；
 * 一旦出现字段/方法声明，就是两个成员，@Hidden 不能跨过去。
 * 返回 true 表示 code[from, to) 里除了注解和空白没有别的东西。
 */
function onlyAnnotationsBetween(code, from, to) {
  let i = from;
  while (i < to) {
    const ch = code[i];
    if (/\s/.test(ch)) {
      i += 1;
      continue;
    }
    if (ch === '@') {
      i += 1;
      while (i < to && /[A-Za-z0-9_$.]/.test(code[i])) i += 1;
      while (i < to && /\s/.test(code[i])) i += 1;
      if (code[i] === '(') i = readBalanced(code, i) + 1;
      continue;
    }
    return false;
  }
  return true;
}

function parseController(file) {
  const code = stripJavaComments(readText(file));
  const classMatch = /\bclass\s+[A-Za-z_$][\w$]*/.exec(code);
  if (!classMatch) return { endpoints: [], hidden: false, hiddenMethods: 0, unresolved: [] };

  const annotations = [];
  const annotationRe = /@(RequestMapping|GetMapping|PostMapping|PutMapping|DeleteMapping|PatchMapping|Hidden)\b/g;
  let match;
  while ((match = annotationRe.exec(code)) !== null) {
    const kind = match[1];
    let cursor = annotationRe.lastIndex;
    while (cursor < code.length && /\s/.test(code[cursor])) cursor += 1;
    let args = '';
    if (kind !== 'Hidden' && code[cursor] === '(') {
      const end = readBalanced(code, cursor);
      args = code.slice(cursor + 1, end);
      annotationRe.lastIndex = end + 1;
    }
    annotations.push({ kind, index: match.index, end: annotationRe.lastIndex, args });
  }

  // 类级注解：@Hidden 整类跳过；@RequestMapping 作为所有方法的公共前缀。
  let classHidden = false;
  const classPaths = [];
  // 方法级注解按成员分组；@Hidden 写在映射注解前或后都归到同一成员。
  const methodGroups = [];
  let current = null;

  for (const annotation of annotations) {
    if (annotation.index < classMatch.index) {
      if (annotation.kind === 'Hidden') {
        classHidden = true;
      } else {
        const parsed = parseMappingAnnotation(annotation.kind, annotation.args);
        if (!parsed.unresolved) classPaths.push(...parsed.paths);
      }
      continue;
    }

    if (!current || !onlyAnnotationsBetween(code, current.end, annotation.index)) {
      current = { hidden: false, mappings: [], end: annotation.index };
      methodGroups.push(current);
    }
    current.end = annotation.end;
    if (annotation.kind === 'Hidden') current.hidden = true;
    else current.mappings.push(annotation);
  }

  const endpoints = [];
  const unresolved = [];
  let hiddenMethods = 0;
  if (!classHidden) {
    const bases = classPaths.length ? classPaths : [''];
    for (const group of methodGroups) {
      if (group.mappings.length === 0) continue;
      if (group.hidden) {
        hiddenMethods += 1;
        continue;
      }
      for (const annotation of group.mappings) {
        const parsed = parseMappingAnnotation(annotation.kind, annotation.args);
        if (parsed.unresolved) {
          unresolved.push({ controller: rel(file), annotation: `@${annotation.kind}` });
          continue;
        }
        for (const base of bases) {
          for (const sub of parsed.paths) {
            for (const method of parsed.methods) {
              endpoints.push({ method, path: joinPath(base, sub), controller: rel(file) });
            }
          }
        }
      }
    }
  }

  return { endpoints, hidden: classHidden, hiddenMethods, unresolved };
}

function compareApi() {
  if (!existsSync(OPENAPI_FILE)) throw new Error(`缺少 ${rel(OPENAPI_FILE)}`);
  const routes = parseGatewayRoutes();
  const prefixesByService = new Map();
  for (const route of routes) {
    if (!prefixesByService.has(route.service)) prefixesByService.set(route.service, new Set());
    prefixesByService.get(route.service).add(route.prefix);
  }

  const doc = readJson(OPENAPI_FILE);
  const docPaths = [];
  const docKeys = new Set();
  for (const [path, item] of Object.entries(doc.paths ?? {})) {
    const methods = Object.keys(item)
      .filter((key) => HTTP_METHOD_SET.has(key.toUpperCase()))
      .map((key) => key.toUpperCase());
    docPaths.push({ path, methods });
    for (const method of methods) docKeys.add(`${method} ${normalizePath(path)}`);
  }

  const controllerFiles = findControllerFiles();
  const serviceNameCache = new Map();
  const endpoints = [];
  const hiddenControllers = [];
  const unresolvedEndpoints = [];
  const skippedControllers = [];
  let hiddenMethods = 0;

  for (const file of controllerFiles) {
    const serviceDir = findServiceDir(file);
    if (!serviceDir) {
      skippedControllers.push({ controller: rel(file), reason: '找不到所属服务的 application.yaml' });
      continue;
    }
    if (!serviceNameCache.has(serviceDir)) {
      const name = readApplicationName(join(serviceDir, 'src', 'main', 'resources', 'application.yaml'));
      serviceNameCache.set(serviceDir, name ?? `(未命名: ${rel(serviceDir)})`);
    }
    const service = serviceNameCache.get(serviceDir);
    const parsed = parseController(file);
    if (parsed.hidden) {
      hiddenControllers.push({ service, controller: rel(file) });
      continue;
    }
    hiddenMethods += parsed.hiddenMethods;
    for (const item of parsed.unresolved) unresolvedEndpoints.push({ ...item, service });
    for (const endpoint of parsed.endpoints) {
      endpoints.push({ ...endpoint, service });
    }
  }

  // 同一服务里重复的 method+path 只留一条（例如类级路径数组展开后的重复）。
  const uniqueEndpoints = [];
  const seen = new Set();
  for (const endpoint of endpoints) {
    const key = `${endpoint.service}|${endpoint.method}|${normalizePath(endpoint.path)}`;
    if (seen.has(key)) continue;
    seen.add(key);
    uniqueEndpoints.push(endpoint);
  }

  const missingInOpenapi = [];
  const unroutedCode = [];
  for (const endpoint of uniqueEndpoints) {
    const prefixes = [...(prefixesByService.get(endpoint.service) ?? [])].sort((a, b) => a.localeCompare(b));
    if (prefixes.length === 0) {
      unroutedCode.push({ service: endpoint.service, method: endpoint.method, path: endpoint.path, controller: endpoint.controller });
      continue;
    }
    const documented = prefixes.some((prefix) => docKeys.has(`${endpoint.method} ${normalizePath(prefix + endpoint.path)}`));
    if (!documented) {
      missingInOpenapi.push({
        service: endpoint.service,
        method: endpoint.method,
        path: endpoint.path,
        gatewayPaths: prefixes.map((prefix) => normalizePath(prefix + endpoint.path)),
        controller: endpoint.controller,
      });
    }
  }

  const codeKeys = new Set(uniqueEndpoints.map((endpoint) => (
    `${endpoint.service}|${endpoint.method}|${normalizePath(endpoint.path)}`
  )));
  const missingInCode = [];
  const unroutedDocPaths = [];
  for (const entry of docPaths) {
    let route = null;
    for (const candidate of routes) {
      const prefix = candidate.prefix;
      if (entry.path === prefix || entry.path.startsWith(`${prefix}/`)) {
        if (!route || prefix.length > route.prefix.length) route = candidate;
      }
    }
    if (!route) {
      unroutedDocPaths.push({ path: entry.path });
      continue;
    }
    const suffix = entry.path.slice(route.prefix.length) || '/';
    for (const method of entry.methods) {
      if (!codeKeys.has(`${route.service}|${method}|${normalizePath(suffix)}`)) {
        missingInCode.push({ service: route.service, method, path: entry.path });
      }
    }
  }

  const byPath = (a, b) => `${a.method} ${a.path}`.localeCompare(`${b.method} ${b.path}`);
  missingInOpenapi.sort(byPath);
  missingInCode.sort((a, b) => `${a.method} ${a.path}`.localeCompare(`${b.method} ${b.path}`));

  return {
    checked: {
      openapiFile: rel(OPENAPI_FILE),
      gatewayFile: rel(GATEWAY_FILE),
      services: prefixesByService.size,
      routes: routes.length,
      controllers: controllerFiles.length,
      endpoints: uniqueEndpoints.length,
      hiddenMethods,
      hiddenControllers: hiddenControllers.length,
      hiddenControllersList: hiddenControllers,
      unresolvedEndpoints: unresolvedEndpoints.length,
      unresolvedList: unresolvedEndpoints,
      skippedControllers,
      openapiPaths: docPaths.length,
      openapiOperations: docPaths.reduce((sum, entry) => sum + entry.methods.length, 0),
    },
    missingInOpenapi,
    missingInCode,
    unroutedCode,
    unroutedDocPaths,
  };
}

// ---------------------------------------------------------------------------
// 输出与退出码
// ---------------------------------------------------------------------------

const args = process.argv.slice(2);
const jsonMode = args.includes('--json');
const reportOnly = args.includes('--report-only');
const modelOnly = args.includes('--model-only');
const knownArgs = new Set(['--json', '--report-only', '--model-only', '--help', '-h']);
const unknownArgs = args.filter((arg) => !knownArgs.has(arg));

if (args.includes('--help') || args.includes('-h')) {
  console.log([
    '用法：node scripts/check-docs-drift.mjs [--json] [--report-only] [--model-only]',
    '',
    '  --json         只输出机器可读 JSON（差异清单不截断）',
    '  --report-only  有差异也退出 0，供临时观察/CI 过渡期使用',
    '  --model-only   只对账数据模型（schema.sql ↔ DBML），跳过接口/openapi 阶段',
    '',
    '默认：有差异退出 1，无差异退出 0，解析失败退出 2。',
  ].join('\n'));
  process.exit(0);
}
if (unknownArgs.length > 0) {
  console.error(`[x] 未知参数：${unknownArgs.join(' ')}（--help 查看用法）`);
  process.exit(2);
}

function printList(title, items, formatItem, limit = 50) {
  console.log(`  ${title}：${items.length}`);
  for (const item of items.slice(0, limit)) console.log(`    ${formatItem(item)}`);
  if (items.length > limit) console.log(`    … 另有 ${items.length - limit} 条，见 --json`);
}

function formatColumnDiff(entry) {
  const counts = `schema.sql ${entry.schemaColumns} 列 / DBML ${entry.dbmlColumns} 列`;
  const details = [];
  if (entry.onlySchema.length) details.push(`DBML 缺 ${entry.onlySchema.join(', ')}`);
  if (entry.onlyDbml.length) details.push(`DBML 多 ${entry.onlyDbml.join(', ')}`);
  return `${displayTable(entry.db, entry.table)}：${counts}${details.length ? `（${details.join('；')}）` : ''}`;
}

function main() {
  const model = compareModel();
  // --model-only：接口阶段整体跳过，连 Controller 目录都不走，避免任何 openapi 依赖。
  const api = modelOnly ? null : compareApi();
  const modelDrift = model.missingInSchema.length + model.missingInDbml.length
    + model.columnCountMismatch.length + model.columnNameMismatch.length;
  const apiDrift = api ? api.missingInOpenapi.length + api.missingInCode.length : 0;
  const total = modelDrift + apiDrift;
  const report = {
    model,
    api,
    summary: {
      modelOnly,
      modelDrift,
      // null 表示这次没跑接口阶段，与「跑了但 0 差异」区分开。
      apiDrift: api ? apiDrift : null,
      total,
      hasDrift: total > 0,
    },
  };

  if (jsonMode) {
    console.log(JSON.stringify(report, null, 2));
  } else {
    console.log('文档对账（只读，不修改任何文件）');
    console.log('='.repeat(72));

    console.log(`\n[1/${modelOnly ? 1 : 2}] 数据模型：db/schema.sql ↔ db/ER/*.dbml`);
    const checked = model.checked;
    console.log(
      `  已解析：schema.sql ${checked.schemaTables} 张表 / ${checked.schemaColumns} 列；`
      + `DBML ${checked.dbmlTables} 张表（纳入比较 ${checked.dbmlInScope} 张 / ${checked.dbmlColumns} 列，`
      + `跳过 ${checked.outOfScopeTables} 张不在 schema.sql 的库表、${checked.skippedViews} 个视图）。`,
    );
    if (checked.outOfScopeTables) {
      const dbs = [...new Set(model.outOfScope.map((item) => item.db))].sort();
      console.log(`  跳过的库：${dbs.join('、')}（由 db/nacos-seata.sql 维护，不属于本检查）。`);
    }
    printList('[缺表·schema.sql 没有]', model.missingInSchema,
      (item) => `${displayTable(item.db, item.table)}（DBML ${item.columns.length} 列）`);
    printList('[缺表·DBML 没有]', model.missingInDbml,
      (item) => `${displayTable(item.db, item.table)}（schema.sql ${item.columns.length} 列）`);
    printList('[列数不一致]', model.columnCountMismatch, formatColumnDiff);
    printList('[列名集合不一致]', model.columnNameMismatch, formatColumnDiff);

    if (!api) {
      console.log('\n[跳过] 接口：--model-only 只对账数据模型，不读 Controller 与 openapi。');
    } else {
      console.log('\n[2/2] 接口：Controller ↔ openapi/tj-api.openapi.json');
      console.log(
        `  已解析：${api.checked.controllers} 个 Controller、${api.checked.endpoints} 个端点；`
        + `文档 ${api.checked.openapiPaths} 条路径 / ${api.checked.openapiOperations} 个操作。`,
      );
      if (api.checked.hiddenControllers || api.checked.hiddenMethods) {
        const notes = [];
        if (api.checked.hiddenControllers) notes.push(`${api.checked.hiddenControllers} 个 @Hidden Controller`);
        if (api.checked.hiddenMethods) notes.push(`${api.checked.hiddenMethods} 个 @Hidden 方法`);
        console.log(`  已跳过：${notes.join('、')}（Springdoc 不输出，有意不参与对比）。`);
      }
      if (api.checked.unresolvedEndpoints) {
        console.log(`  已跳过：${api.checked.unresolvedEndpoints} 个端点路径由常量/拼接构成，无法静态解析。`);
      }
      printList('[文档缺·代码有]', api.missingInOpenapi,
        (item) => `${item.method} ${item.path}（${item.service}；网关侧 ${item.gatewayPaths.join(' 或 ')}）`, 80);
      printList('[文档多·代码没有]', api.missingInCode,
        (item) => `${item.method} ${item.path}（${item.service}）`, 80);
      if (api.unroutedCode.length) {
        console.log(`  [提示] 代码里有 ${api.unroutedCode.length} 个端点所属服务没有网关路由，未参与对比。`);
      }
      if (api.unroutedDocPaths.length) {
        console.log(`  [提示] 文档里有 ${api.unroutedDocPaths.length} 条路径不在已知网关前缀下，未参与对比。`);
      }
    }

    console.log(`\n${'='.repeat(72)}`);
    if (api) {
      console.log(
        `汇总：数据模型差异 ${modelDrift} 处，接口差异 ${apiDrift} 处（文档缺 ${api.missingInOpenapi.length}、`
        + `文档多 ${api.missingInCode.length}）。`,
      );
    } else {
      console.log(`汇总：数据模型差异 ${modelDrift} 处（--model-only：接口对账已跳过）。`);
    }
  }

  if (total === 0) {
    if (!jsonMode) console.log(modelOnly ? '[+] 未发现数据模型差异。' : '[+] 未发现差异。');
    process.exit(0);
  }
  if (reportOnly) {
    if (!jsonMode) {
      console.log('[i] --report-only：仍按退出码 0 处理，差异清单供人工确认。');
    }
    process.exit(0);
  }
  if (modelOnly) {
    console.error(`[x] 发现 ${modelDrift} 处数据模型差异（db/schema.sql ↔ db/ER/*.dbml）。脚本不会自动修复。`);
    console.error('    确认后手工更新 db/schema.sql 或 db/ER/*.dbml；暂时观察可用 --report-only。');
  } else {
    console.error(`[x] 发现 ${total} 处差异（数据模型 ${modelDrift}、接口 ${apiDrift}）。脚本不会自动修复。`);
    console.error('    确认后手工更新 db/schema.sql、db/ER/*.dbml、Controller 或重新导出 OpenAPI；');
    console.error('    暂时观察可用 --report-only。');
  }
  process.exit(1);
}

try {
  main();
} catch (error) {
  console.error(`[x] 对账未完成：${error.message}`);
  process.exit(2);
}
