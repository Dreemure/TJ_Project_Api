#!/usr/bin/env node
// =============================================================================
// 权限码一致性检查（只查存在性，不查角色矩阵）
//
// 为什么要有这个脚本：
//   方法级鉴权写成 @PreAuthorize("hasAuthority('资源:动作')")，权限码的实际来源
//   是 privilege 表（种子在 db/schema.sql 的 INSERT INTO `privilege`）。注解里
//   写了一个库里不存在的码时，编译和单元测试都不会报错，但运行期没有任何角色能
//   拿到这个 authority —— 表现是「接口全员 403」，排查时往往先怀疑 token / 网关，
//   很难一眼看到根因。历史上出过这种事，所以在 CI 里前置拦截。
//
// 检查方向（单向，够用就好）：
//   注解里出现的 code  ⊆  privilege 种子里出现的 code
//   库里有、注解没用的码不算错（可能留给网关路径规则，或接口还没迁移过来）。
//
// 取数：
//   Java：递归扫 tj-*/ 下所有 *.java（跳过 target）。先按最小词法去掉 // 与
//         /* */ 注释，再抓 hasAuthority('x') / hasAnyAuthority('x', 'y') 里的
//         单引号字面量。去注释是必要的：源码注释里出现过 hasAuthority('xxx')
//         这种占位示例，直接正则会把 'xxx' 当权限码，导致每次 CI 都报假缺失。
//   SQL：解析 db/schema.sql 里 INSERT INTO `privilege` 的列清单，按 code 对应的
//        列取值（当前是第 6 列）；NULL 与空串跳过。按列名定位而不是硬编码列序，
//        privilege 表加列时不用改脚本。
//
// 用法：
//   node scripts/check-permission-codes.mjs          # 人读输出；有缺失 exit 1
//   node scripts/check-permission-codes.mjs --json   # 机器可读 JSON
//
// 退出码：
//   0  通过（注解里的码都能在种子里找到）
//   1  有缺失
//   2  脚本自身出错（schema 缺失 / 解析不到 INSERT / 一个码都没提取到）
//
// Node 22+，零第三方依赖。
// =============================================================================

import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { dirname, join, relative, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const schemaPath = join(repoRoot, 'db', 'schema.sql');
const jsonMode = process.argv.slice(2).includes('--json');

// ---------------------------------------------------------------------------
// Java 侧：找到文件 → 去注释 → 提取 hasAuthority / hasAnyAuthority 里的码
// ---------------------------------------------------------------------------

/** 只扫顶层 tj-* 模块（tj-message/message-service 这类子工程会被覆盖到）。 */
function listJavaFiles() {
  const modules = readdirSync(repoRoot, { withFileTypes: true })
    .filter((entry) => entry.isDirectory() && entry.name.startsWith('tj-'))
    .map((entry) => entry.name)
    .sort();
  if (modules.length === 0) {
    throw new Error(`仓库根 ${repoRoot} 下没有找到任何 tj-* 模块目录`);
  }

  const javaFiles = [];
  const walk = (dir) => {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      if (entry.isDirectory()) {
        // target 里是编译产物和拷贝的源码，node_modules 只是保险
        if (entry.name === 'target' || entry.name === 'node_modules') continue;
        walk(join(dir, entry.name));
      } else if (entry.isFile() && entry.name.endsWith('.java')) {
        javaFiles.push(join(dir, entry.name));
      }
    }
  };
  for (const moduleName of modules) walk(join(repoRoot, moduleName));
  return javaFiles.sort();
}

/**
 * 去掉 Java 注释，保留字符串/字符字面量与换行。
 * 保留换行是为了让后续报出的行号与原文件一致；文本块（"""）整段原样保留，
 * 因为块内出现的 // 不是注释。
 */
function stripJavaComments(source) {
  let out = '';
  let i = 0;
  const n = source.length;
  while (i < n) {
    const ch = source[i];
    const next = source[i + 1];

    if (ch === '/' && next === '/') {
      i += 2;
      while (i < n && source[i] !== '\n') i += 1;
      continue;
    }

    if (ch === '/' && next === '*') {
      i += 2;
      while (i < n && !(source[i] === '*' && source[i + 1] === '/')) {
        if (source[i] === '\n') out += '\n';
        i += 1;
      }
      i += 2;
      continue;
    }

    if (ch === '"' && source.startsWith('"""', i)) {
      const end = source.indexOf('"""', i + 3);
      const stop = end === -1 ? n : end + 3;
      out += source.slice(i, stop);
      i = stop;
      continue;
    }

    if (ch === '"' || ch === "'") {
      const quote = ch;
      out += ch;
      i += 1;
      while (i < n) {
        const c = source[i];
        out += c;
        if (c === '\\') {
          i += 1;
          if (i < n) {
            out += source[i];
            i += 1;
          }
          continue;
        }
        i += 1;
        if (c === quote) break;
        if (c === '\n') break; // 未闭合的引号：别把后面整段吞掉
      }
      continue;
    }

    out += ch;
    i += 1;
  }
  return out;
}

function buildLineStarts(text) {
  const starts = [0];
  for (let i = 0; i < text.length; i += 1) {
    if (text[i] === '\n') starts.push(i + 1);
  }
  return starts;
}

function lineAt(lineStarts, index) {
  let low = 0;
  let high = lineStarts.length - 1;
  while (low < high) {
    const mid = (low + high + 1) >> 1;
    if (lineStarts[mid] <= index) low = mid;
    else high = mid - 1;
  }
  return low + 1;
}

const AUTHORITY_CALL_RE = /\bhas(?:Any)?Authority\s*\(([^()]*)\)/g;
const SINGLE_QUOTED_RE = /'((?:[^'\\\r\n]|\\.)*)'/g;

/** 返回 Map<code, Set<"相对路径:行号">>。 */
function collectAnnotationCodes(javaFiles) {
  const codes = new Map();
  const filesWithCodes = new Set();

  for (const file of javaFiles) {
    const text = stripJavaComments(readFileSync(file, 'utf8'));
    const lineStarts = buildLineStarts(text);
    const displayPath = relative(repoRoot, file).split(sep).join('/');

    AUTHORITY_CALL_RE.lastIndex = 0;
    let call;
    while ((call = AUTHORITY_CALL_RE.exec(text)) !== null) {
      const args = call[1];
      SINGLE_QUOTED_RE.lastIndex = 0;
      let literal;
      while ((literal = SINGLE_QUOTED_RE.exec(args)) !== null) {
        const code = literal[1].trim();
        if (code === '') continue;
        filesWithCodes.add(file);
        if (!codes.has(code)) codes.set(code, new Set());
        codes.get(code).add(`${displayPath}:${lineAt(lineStarts, call.index)}`);
      }
    }
  }
  return { codes, filesWithCodes };
}

// ---------------------------------------------------------------------------
// SQL 侧：解析 db/schema.sql 里 INSERT INTO `privilege` 的 code 列
// ---------------------------------------------------------------------------

const PRIVILEGE_INSERT_RE = /INSERT\s+INTO\s+`?privilege`?\s*(?:\(([^)]*)\))?\s*VALUES\b/gi;

/**
 * 从 VALUES 之后截到本条语句的结尾分号。
 * 逐字符扫括号深度与字符串，避免把值里的 '(' / ';' 当成语法。
 */
function readSqlStatementBody(sql, start) {
  let depth = 0;
  let inString = false;
  for (let i = start; i < sql.length; i += 1) {
    const ch = sql[i];
    if (inString) {
      if (ch === '\\') {
        i += 1;
        continue;
      }
      if (ch === "'") {
        if (sql[i + 1] === "'") {
          i += 1;
          continue;
        }
        inString = false;
      }
      continue;
    }
    if (ch === "'") {
      inString = true;
      continue;
    }
    if (ch === '(') {
      depth += 1;
      continue;
    }
    if (ch === ')') {
      depth = Math.max(0, depth - 1);
      continue;
    }
    if (ch === ';' && depth === 0) return sql.slice(start, i);
  }
  return sql.slice(start);
}

/**
 * 把 `(a, b, ...), (c, d, ...)` 拆成字段数组。
 * 只处理 INSERT 值列表用到的语法：单引号字符串（含 '' / \' 转义）、
 * 括号嵌套（NOW()、UUID() 之类）、顶层逗号。
 */
function parseSqlTuples(valuesText) {
  const tuples = [];
  let i = 0;
  while (i < valuesText.length) {
    while (i < valuesText.length && valuesText[i] !== '(') i += 1;
    if (i >= valuesText.length) break;

    i += 1; // 跳过字段列表的左括号
    const fields = [];
    let depth = 0;
    let inString = false;
    let fieldStart = i;

    for (; i < valuesText.length; i += 1) {
      const ch = valuesText[i];
      if (inString) {
        if (ch === '\\') {
          i += 1;
          continue;
        }
        if (ch === "'") {
          if (valuesText[i + 1] === "'") {
            i += 1;
            continue;
          }
          inString = false;
        }
        continue;
      }
      if (ch === "'") {
        inString = true;
        continue;
      }
      if (ch === '(') {
        depth += 1;
        continue;
      }
      if (ch === ')') {
        if (depth > 0) {
          depth -= 1;
          continue;
        }
        fields.push(valuesText.slice(fieldStart, i).trim());
        i += 1; // 跳过行尾右括号
        tuples.push(fields);
        break;
      }
      if (ch === ',' && depth === 0) {
        fields.push(valuesText.slice(fieldStart, i).trim());
        fieldStart = i + 1;
      }
    }

    if (i >= valuesText.length) break;
  }
  return tuples;
}

/** 解出 SQL 字符串字面量；NULL 或非字符串字面量返回 null。 */
function decodeSqlString(field) {
  const text = field.trim();
  if (text === '' || /^null$/i.test(text)) return null;
  if (text.length < 2 || !text.startsWith("'") || !text.endsWith("'")) return null;

  let out = '';
  for (let i = 1; i < text.length - 1; i += 1) {
    const ch = text[i];
    if (ch === '\\') {
      const next = text[i + 1];
      i += 1;
      if (next === undefined) break;
      if (next === 'n') out += '\n';
      else if (next === 'r') out += '\r';
      else if (next === 't') out += '\t';
      else out += next;
      continue;
    }
    if (ch === "'" && text[i + 1] === "'") {
      out += "'";
      i += 1;
      continue;
    }
    out += ch;
  }
  return out;
}

function extractPrivilegeCodes(sql) {
  const codes = new Set();
  let insertCount = 0;
  let codeIndex = null;

  PRIVILEGE_INSERT_RE.lastIndex = 0;
  let match;
  while ((match = PRIVILEGE_INSERT_RE.exec(sql)) !== null) {
    insertCount += 1;
    const columnsText = match[1];
    let expectedIndex = 5; // 兜底：schema 约定 code 是第 6 列
    let expectedLength = null;

    if (columnsText) {
      const columns = columnsText
        .split(',')
        .map((column) => column.trim().replace(/^`|`$/g, '').toLowerCase());
      const found = columns.indexOf('code');
      if (found < 0) {
        throw new Error('db/schema.sql 的 INSERT INTO `privilege` 列清单里没有 code 列');
      }
      expectedIndex = found;
      expectedLength = columns.length;
    }

    if (codeIndex !== null && codeIndex !== expectedIndex) {
      throw new Error('db/schema.sql 里多条 INSERT INTO `privilege` 的 code 列位置不一致');
    }
    codeIndex = expectedIndex;

    const valuesStart = match.index + match[0].length;
    const tuples = parseSqlTuples(readSqlStatementBody(sql, valuesStart));
    if (tuples.length === 0) {
      throw new Error('db/schema.sql 的 INSERT INTO `privilege` 解析不到任何数据行');
    }

    for (const [rowIndex, tuple] of tuples.entries()) {
      if (expectedLength !== null && tuple.length !== expectedLength) {
        throw new Error(
          `db/schema.sql 的 INSERT INTO \`privilege\` 第 ${rowIndex + 1} 行有 ${tuple.length} 列，`
          + `列清单声明 ${expectedLength} 列`,
        );
      }
      const raw = tuple[codeIndex] ?? '';
      const code = decodeSqlString(raw);
      if (code === null) continue; // NULL / 空值 / 非字符串：没有权限码
      const trimmed = code.trim();
      if (trimmed === '') continue;
      codes.add(trimmed);
    }
  }

  if (insertCount === 0) {
    throw new Error('db/schema.sql 里没有找到 INSERT INTO `privilege` 语句');
  }
  return codes;
}

// ---------------------------------------------------------------------------
// 入口
// ---------------------------------------------------------------------------

function check() {
  if (!existsSync(schemaPath)) {
    throw new Error(`找不到权限码种子文件：${schemaPath}`);
  }

  const javaFiles = listJavaFiles();
  const { codes: annotationCodes, filesWithCodes } = collectAnnotationCodes(javaFiles);
  const dbCodes = extractPrivilegeCodes(readFileSync(schemaPath, 'utf8'));

  if (annotationCodes.size === 0) {
    throw new Error('没有从 tj-*/**/*.java 的 hasAuthority(...) 里提取到任何权限码，疑似提取规则失效');
  }
  if (dbCodes.size === 0) {
    throw new Error('没有从 db/schema.sql 的 privilege 种子里提取到任何权限码');
  }

  const missing = [...annotationCodes.keys()].filter((code) => !dbCodes.has(code)).sort();
  const dbOnlyCodes = [...dbCodes].filter((code) => !annotationCodes.has(code)).sort();

  return {
    ok: missing.length === 0,
    scannedJavaFiles: javaFiles.length,
    javaFilesWithCodes: filesWithCodes.size,
    annotationCodes: [...annotationCodes.keys()].sort(),
    dbCodes: [...dbCodes].sort(),
    missing,
    missingDetails: missing.map((code) => ({
      code,
      locations: [...annotationCodes.get(code)].sort(),
    })),
    dbOnlyCodes,
  };
}

function printReport(result) {
  const lines = [];
  lines.push('权限码一致性检查（@PreAuthorize hasAuthority → db/schema.sql privilege.code）');
  lines.push('');
  lines.push(
    `扫描 Java 文件：${result.scannedJavaFiles} 个（其中 ${result.javaFilesWithCodes} 个含权限码；`
    + 'tj-*，已排除 target）',
  );
  lines.push('');
  lines.push(`注解权限码（${result.annotationCodes.length}）：`);
  for (const code of result.annotationCodes) lines.push(`  ${code}`);
  lines.push('');
  lines.push(`种子权限码（${result.dbCodes.length}，db/schema.sql）：`);
  for (const code of result.dbCodes) lines.push(`  ${code}`);
  lines.push('');

  if (result.ok) {
    lines.push('缺失（注解有、库中没有）：0');
    lines.push('');
    lines.push(`[+] 通过：注解里的 ${result.annotationCodes.length} 个权限码都能在 privilege 种子里找到。`);
  } else {
    lines.push(`缺失（注解有、库中没有）：${result.missing.length}`);
    for (const detail of result.missingDetails) {
      lines.push(`  [x] ${detail.code}`);
      for (const location of detail.locations) lines.push(`        ${location}`);
    }
    lines.push('');
    lines.push('[x] 失败：先在 db/schema.sql 的 privilege 种子补上缺失码（或修正注解），再重跑本脚本。');
  }

  if (result.dbOnlyCodes.length > 0) {
    lines.push('');
    lines.push(`[i] 库里有、注解未使用：${result.dbOnlyCodes.length} 个，不判失败。`);
  }
  console.log(lines.join('\n'));
}

const helpText = [
  '用法：node scripts/check-permission-codes.mjs [--json]',
  '',
  '检查 @PreAuthorize 里 hasAuthority/hasAnyAuthority 用到的权限码是否都存在于',
  'db/schema.sql 的 INSERT INTO `privilege` 种子里。',
  '',
  '  --json   输出机器可读 JSON（stdout 只有 JSON）',
  '',
  '退出码：0 通过；1 有缺失；2 脚本自身出错。',
].join('\n');

const args = process.argv.slice(2);
if (args.includes('--help') || args.includes('-h')) {
  console.log(helpText);
  process.exit(0);
}

const unknownArgs = args.filter((arg) => arg !== '--json');
if (unknownArgs.length > 0) {
  console.error(`[x] 不认识的参数：${unknownArgs.join(' ')}`);
  console.error(helpText);
  process.exit(2);
}

try {
  const result = check();
  if (jsonMode) {
    console.log(JSON.stringify(result, null, 2));
  } else {
    printReport(result);
  }
  process.exit(result.ok ? 0 : 1);
} catch (error) {
  if (jsonMode) {
    console.log(JSON.stringify({ ok: false, error: error.message }, null, 2));
  } else {
    console.error(`[x] ${error.message}`);
  }
  process.exit(2);
}
