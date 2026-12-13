#!/usr/bin/env node
// =============================================================================
// 检查「模块内 application.yaml 的 tj.* 默认值」与「docker/nacos/<service>.yaml」
// 之间的漂移。
//
// 为什么要有这个脚本：
//   同一个开关存在两个来源——模块里的 application.yaml（本地/兜底默认值）和
//   docker/nacos/ 下发的运行时配置。Spring 的优先级是 Nacos > application.yaml，
//   所以两边不一致时，**线上表现只看 Nacos**，本地却按 application.yaml 跑；
//   排查时"本地明明是 true，线上就是不生效"往往就是这里。
//   更常见的是反过来：本地兜底默认值改了，Nacos 没改，线上悄悄还是旧值。
//
// 检查三类（按服务）：
//   仅本地   —— application.yaml（含 application-local.yaml 覆盖）有、对应的
//               *-service.yaml 没有
//   仅 Nacos  —— *-service.yaml 有、application.yaml 没有（生产独有配置，默认不算失败）
//   值不同   —— 两边都有，但值不同
//
// 用法：
//   node scripts/check-config-drift.mjs              # 只报告，不阻断（CI 用）
//   node scripts/check-config-drift.mjs --strict     # 有未列入白名单的漂移则退出 1
//   node scripts/check-config-drift.mjs --whitelist <file>   # 换一份白名单
//
// 白名单（默认 scripts/config-drift-whitelist.json）用于声明"本地 dev 专属、
// 本来就不该出现在 Nacos 的键"，格式见该文件。application-local.yaml 的值
// 会覆盖同名键后参与比较；其中的 dev 专属键应在白名单里登记，否则 --strict 会报。
//
// 只比较 tj.* 子树：server.port、spring.datasource 这些每个环境本来就不一样，
// 强行比较只会制造噪音。
// =============================================================================

import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { dirname, join, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const nacosDir = join(repoRoot, 'docker', 'nacos');
const defaultWhitelistPath = join(repoRoot, 'scripts', 'config-drift-whitelist.json');

const IGNORED_DIRS = new Set([
  '.git', '.github', '.idea', '.mvn', 'db', 'docker', 'docs', 'k8s', 'logs',
  'node_modules', 'openapi', 'scripts', 'target',
]);

// ---------------------------------------------------------------------------
// 一个够用的 YAML 子集解析器。
//
// docker/nacos/ 与 application.yaml 都是人写的普通 YAML，没有锚点、多文档和
// 复杂标签；引 js-yaml 又要凭空加一个依赖（仓库里连 package.json 都没有）。
// 这里只支持本仓库实际用到的写法：嵌套 mapping、`-` 序列、行内 [..] / {..}、
// 以及 | / > 块标量。遇到不认识的缩进直接抛错，而不是猜错后给出假漂移。
// ---------------------------------------------------------------------------

function stripComment(line) {
  let quote = null;
  for (let i = 0; i < line.length; i += 1) {
    const ch = line[i];
    if (quote) {
      if (ch === quote) quote = null;
      continue;
    }
    if (ch === '"' || ch === "'") {
      quote = ch;
      continue;
    }
    if (ch === '#' && (i === 0 || /\s/.test(line[i - 1]))) return line.slice(0, i);
  }
  return line;
}

/** 数一行里的 [ ] / { } 是否配平（忽略引号内的内容），用于拼接跨行的行内集合。 */
function isBalancedFlow(text) {
  let depth = 0;
  let quote = null;
  for (const ch of text) {
    if (quote) {
      if (ch === quote) quote = null;
      continue;
    }
    if (ch === '"' || ch === "'") quote = ch;
    else if (ch === '[' || ch === '{') depth += 1;
    else if (ch === ']' || ch === '}') depth -= 1;
  }
  return depth <= 0;
}

/**
 * spring.config.import 写成了跨行的行内序列：
 *   import:
 *     [
 *       'optional:nacos:shared-spring.yaml',
 *       ...
 *     ]
 * YAML 允许，但逐行解析会把 `[` 当成一个 key。这里先把这类跨行集合拼成一行。
 */
function joinFlowCollections(lines) {
  const out = [];
  for (let i = 0; i < lines.length; i += 1) {
    const line = lines[i];
    const trimmed = line.trim();
    if ((trimmed === '[' || trimmed === '{') && !isBalancedFlow(trimmed)) {
      let joined = trimmed;
      let j = i + 1;
      for (; j < lines.length; j += 1) {
        joined += ` ${lines[j].trim()}`;
        if (isBalancedFlow(joined)) break;
      }
      out.push(`${' '.repeat(line.length - line.trimStart().length)}${joined}`);
      i = j;
    } else {
      out.push(line);
    }
  }
  return out;
}

/** 把 `- method: POST` 拆成 `-` + 缩进两格的 `method: POST`，让主解析器只处理一种形状。 */
function expandInlineMapItems(lines) {
  const out = [];
  for (const line of lines) {
    const indent = line.length - line.trimStart().length;
    const body = line.trimStart();
    const match = /^- ([A-Za-z0-9_.-]+)\s*:(?=\s|$)(.*)$/.exec(body);
    if (match) {
      out.push(`${' '.repeat(indent)}-`);
      out.push(`${' '.repeat(indent + 2)}${match[1]}:${match[2]}`);
    } else {
      out.push(line);
    }
  }
  return out;
}

function splitFlow(body) {
  const parts = [];
  let quote = null;
  let depth = 0;
  let start = 0;
  for (let i = 0; i < body.length; i += 1) {
    const ch = body[i];
    if (quote) {
      if (ch === quote) quote = null;
      continue;
    }
    if (ch === '"' || ch === "'") {
      quote = ch;
    } else if (ch === '[' || ch === '{') {
      depth += 1;
    } else if (ch === ']' || ch === '}') {
      depth -= 1;
    } else if (ch === ',' && depth === 0) {
      parts.push(body.slice(start, i));
      start = i + 1;
    }
  }
  parts.push(body.slice(start));
  return parts.map((part) => part.trim()).filter((part) => part.length > 0);
}

function parseScalar(text) {
  const value = text.trim();
  if (value.length >= 2 && value.startsWith("'") && value.endsWith("'")) {
    return value.slice(1, -1).replaceAll("''", "'");
  }
  if (value.length >= 2 && value.startsWith('"') && value.endsWith('"')) {
    return value.slice(1, -1);
  }
  if (value.startsWith('[') && value.endsWith(']')) {
    return splitFlow(value.slice(1, -1)).map(parseScalar);
  }
  if (value.startsWith('{') && value.endsWith('}')) {
    const map = {};
    for (const part of splitFlow(value.slice(1, -1))) {
      const colon = part.indexOf(':');
      if (colon === -1) throw new Error(`无法解析行内 mapping：${part}`);
      map[part.slice(0, colon).trim()] = parseScalar(part.slice(colon + 1));
    }
    return map;
  }
  return value;
}

function nextMeaningfulLine(lines, from) {
  let i = from;
  while (i < lines.length) {
    const trimmed = lines[i].trim();
    if (trimmed !== '' && !trimmed.startsWith('#')) return i;
    i += 1;
  }
  return -1;
}

function parseBlock(lines, start, indent) {
  const first = lines[start].trimStart();
  const isSequence = first === '-' || first.startsWith('- ');
  const node = isSequence ? [] : {};
  let i = start;

  while (i < lines.length) {
    const line = lines[i];
    const trimmed = line.trim();
    if (trimmed === '' || trimmed.startsWith('#')) {
      i += 1;
      continue;
    }
    const currentIndent = line.length - line.trimStart().length;
    if (currentIndent < indent) break;
    if (currentIndent > indent) {
      throw new Error(`第 ${i + 1} 行缩进异常：${line}`);
    }

    if (isSequence) {
      if (trimmed === '-') {
        const next = nextMeaningfulLine(lines, i + 1);
        if (next === -1) {
          node.push(null);
          i = lines.length;
          continue;
        }
        const childIndent = lines[next].length - lines[next].trimStart().length;
        if (childIndent <= indent) {
          node.push(null);
          i += 1;
        } else {
          const [child, nextIndex] = parseBlock(lines, next, childIndent);
          node.push(child);
          i = nextIndex;
        }
      } else if (trimmed.startsWith('- ')) {
        node.push(parseScalar(trimmed.slice(2)));
        i += 1;
      } else {
        throw new Error(`第 ${i + 1} 行不是序列项：${line}`);
      }
      continue;
    }

    const colon = trimmed.indexOf(':');
    if (colon === -1) throw new Error(`第 ${i + 1} 行缺少冒号：${line}`);
    const key = trimmed.slice(0, colon).trim();
    const rest = trimmed.slice(colon + 1).trim();

    if (rest === '') {
      const next = nextMeaningfulLine(lines, i + 1);
      const childIndent = next === -1 ? -1 : lines[next].length - lines[next].trimStart().length;
      if (next !== -1 && childIndent > indent) {
        const [child, nextIndex] = parseBlock(lines, next, childIndent);
        node[key] = child;
        i = nextIndex;
      } else {
        node[key] = null;
        i += 1;
      }
    } else if (/^[|>][+-]?$/.test(rest)) {
      const blockLines = [];
      let contentIndent = null;
      let j = i + 1;
      while (j < lines.length) {
        const raw = lines[j];
        if (raw.trim() === '') {
          blockLines.push('');
          j += 1;
          continue;
        }
        const rawIndent = raw.length - raw.trimStart().length;
        if (rawIndent <= indent) break;
        if (contentIndent === null) contentIndent = rawIndent;
        blockLines.push(raw.slice(contentIndent));
        j += 1;
      }
      const text = blockLines.join(rest.startsWith('>') ? ' ' : '\n').trim();
      node[key] = rest.startsWith('>') ? text : `${text}\n`;
      i = j;
    } else {
      node[key] = parseScalar(rest);
      i += 1;
    }
  }

  return [node, i];
}

function parseYaml(text) {
  const normalized = text.replace(/^\uFEFF/, '').replace(/\r\n?/g, '\n');
  const withoutComments = normalized.split('\n').map(stripComment);
  const lines = expandInlineMapItems(joinFlowCollections(withoutComments));
  const first = nextMeaningfulLine(lines, 0);
  if (first === -1) return {};
  const indent = lines[first].length - lines[first].trimStart().length;
  const [doc, consumed] = parseBlock(lines, first, indent);
  if (nextMeaningfulLine(lines, consumed) !== -1) {
    throw new Error(`第 ${nextMeaningfulLine(lines, consumed) + 1} 行未能解析（缩进不一致？）`);
  }
  return doc;
}

// ---------------------------------------------------------------------------
// 取值与比较
// ---------------------------------------------------------------------------

/** 把 mapping 展平成 `a.b.c` → 叶子值；序列作为整体保留，避免逐项比较时错位。 */
function flatten(node, prefix = '', out = {}) {
  if (node === null || typeof node !== 'object' || Array.isArray(node)) {
    if (prefix) out[prefix] = node;
    return out;
  }
  for (const [key, value] of Object.entries(node)) {
    flatten(value, prefix ? `${prefix}.${key}` : key, out);
  }
  return out;
}

/** 序列按内容排序后比较：白名单/敏感路径的顺序不影响语义。 */
function canonical(value) {
  if (Array.isArray(value)) {
    return JSON.stringify(
      value.map((item) => (item && typeof item === 'object' ? sortObject(item) : item))
        .map((item) => JSON.stringify(item))
        .sort(),
    );
  }
  if (value && typeof value === 'object') return JSON.stringify(sortObject(value));
  return value === null ? '' : String(value);
}

function sortObject(value) {
  if (Array.isArray(value)) return value.map(sortObject);
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.keys(value).sort().map((key) => [key, sortObject(value[key])]));
  }
  return value;
}

function formatValue(value) {
  if (Array.isArray(value)) {
    const text = value.map((item) => (typeof item === 'object' ? JSON.stringify(sortObject(item)) : item)).join(', ');
    const shown = text.length > 90 ? `${text.slice(0, 90)}…` : text;
    return `[${value.length} 项] ${shown}`;
  }
  if (value && typeof value === 'object') return JSON.stringify(value);
  const text = String(value ?? '');
  return text.length > 90 ? `${text.slice(0, 90)}…` : text;
}

// ---------------------------------------------------------------------------
// 白名单
// ---------------------------------------------------------------------------

function loadWhitelist(path) {
  if (!existsSync(path)) {
    console.warn(`[!] 白名单文件不存在，按空白名单处理：${path}`);
    return [];
  }
  const parsed = JSON.parse(readFileSync(path, 'utf8'));
  const entries = Array.isArray(parsed) ? parsed : parsed.entries;
  if (!Array.isArray(entries)) throw new Error(`白名单格式错误（缺少 entries 数组）：${path}`);
  return entries.filter((entry) => entry && entry.service && entry.key);
}

function globToRegExp(glob) {
  const escaped = glob.replace(/[.+?^${}()|[\]\\]/g, '\\$&').split('*').join('.*');
  return new RegExp(`^${escaped}$`);
}

function whitelistEntryFor(service, key, entries) {
  return entries.find((entry) => {
    if (entry.service !== '*' && entry.service !== service) return false;
    return globToRegExp(entry.key).test(key);
  });
}

// ---------------------------------------------------------------------------
// 服务发现与比较
// ---------------------------------------------------------------------------

function findServices() {
  const services = [];
  for (const entry of readdirSync(repoRoot, { withFileTypes: true })) {
    if (!entry.isDirectory() || IGNORED_DIRS.has(entry.name)) continue;
    const base = join(repoRoot, entry.name);
    const candidates = [base];
    for (const sub of readdirSync(base, { withFileTypes: true })) {
      if (sub.isDirectory() && !IGNORED_DIRS.has(sub.name)) candidates.push(join(base, sub.name));
    }
    for (const dir of candidates) {
      const appFile = join(dir, 'src', 'main', 'resources', 'application.yaml');
      if (existsSync(appFile)) services.push({ dir, appFile });
    }
  }
  return services.sort((a, b) => a.dir.localeCompare(b.dir));
}

function tjKeys(file) {
  const doc = parseYaml(readFileSync(file, 'utf8'));
  return doc.tj === undefined ? {} : flatten(doc.tj, 'tj');
}

/** 本地视角：application.yaml 打底，application-local.yaml（local profile）覆盖同名键。 */
function localTj(service) {
  const base = tjKeys(service.appFile);
  const profileFile = join(dirname(service.appFile), 'application-local.yaml');
  if (!existsSync(profileFile)) return base;
  return { ...base, ...tjKeys(profileFile) };
}

function checkService(service, whitelist) {
  const doc = parseYaml(readFileSync(service.appFile, 'utf8'));
  const name = doc.spring?.application?.name;
  if (!name) throw new Error(`${service.appFile} 里找不到 spring.application.name`);

  const nacosFile = join(nacosDir, `${name}.yaml`);
  if (!existsSync(nacosFile)) {
    throw new Error(`${name} 对应的 Nacos 配置不存在：${nacosFile}`);
  }

  const local = localTj(service);
  const nacos = tjKeys(nacosFile);
  const drift = { onlyLocal: [], onlyNacos: [], valueDiff: [], ignored: [] };

  for (const [key, value] of Object.entries(local)) {
    if (!(key in nacos)) {
      const entry = whitelistEntryFor(name, key, whitelist);
      const item = { key, value, reason: entry?.reason };
      if (entry) drift.ignored.push(item);
      else drift.onlyLocal.push(item);
    } else if (canonical(value) !== canonical(nacos[key])) {
      const entry = whitelistEntryFor(name, key, whitelist);
      const item = { key, local: value, nacos: nacos[key], reason: entry?.reason };
      if (entry) drift.ignored.push(item);
      else drift.valueDiff.push(item);
    }
  }
  for (const [key, value] of Object.entries(nacos)) {
    if (!(key in local)) drift.onlyNacos.push({ key, value });
  }

  return { name, nacosFile, ...drift };
}

// ---------------------------------------------------------------------------
// 入口
// ---------------------------------------------------------------------------

const args = process.argv.slice(2);
if (args.includes('--help') || args.includes('-h')) {
  console.log('用法：node scripts/check-config-drift.mjs [--strict] [--whitelist <file>]');
  process.exit(0);
}
const strict = args.includes('--strict');
const whitelistIndex = args.indexOf('--whitelist');
const whitelistPath = whitelistIndex === -1 ? defaultWhitelistPath : resolve(process.cwd(), args[whitelistIndex + 1] ?? '');
if (whitelistIndex !== -1 && !args[whitelistIndex + 1]) {
  console.error('[x] --whitelist 需要跟一个文件路径');
  process.exit(2);
}

const whitelist = loadWhitelist(whitelistPath);
const services = findServices();
if (services.length === 0) {
  console.error(`[x] 没有找到任何 src/main/resources/application.yaml（仓库根：${repoRoot}）`);
  process.exit(2);
}

const results = [];
let failed = false;
for (const service of services) {
  try {
    results.push(checkService(service, whitelist));
  } catch (error) {
    failed = true;
    console.error(`[x] ${service.dir}${sep}: ${error.message}`);
  }
}

const totals = { onlyLocal: 0, onlyNacos: 0, valueDiff: 0, ignored: 0 };
for (const result of results) {
  for (const key of Object.keys(totals)) totals[key] += result[key].length;
  const counts = [
    `仅本地 ${result.onlyLocal.length}`,
    `仅 Nacos ${result.onlyNacos.length}`,
    `值不同 ${result.valueDiff.length}`,
  ];
  if (result.ignored.length > 0) counts.push(`白名单忽略 ${result.ignored.length}`);
  console.log(`\n${result.name}: ${counts.join(' / ')}`);

  for (const item of result.onlyLocal) {
    console.log(`  [仅本地] ${item.key} = ${formatValue(item.value)}`);
  }
  for (const item of result.valueDiff) {
    console.log(`  [值不同] ${item.key}`);
    console.log(`      本地: ${formatValue(item.local)}`);
    console.log(`      Nacos: ${formatValue(item.nacos)}`);
  }
  for (const item of result.onlyNacos) {
    console.log(`  [仅 Nacos] ${item.key} = ${formatValue(item.value)}`);
  }
  if (result.ignored.length > 0) {
    for (const item of result.ignored) {
      const value = 'nacos' in item
        ? `本地 ${formatValue(item.local)} / Nacos ${formatValue(item.nacos)}`
        : formatValue(item.value);
      console.log(`  [已忽略] ${item.key}：${value}（${item.reason ?? '白名单'}）`);
    }
  }
}

console.log('\n' + '='.repeat(72));
console.log(
  `汇总：${results.length} 个服务；仅本地 ${totals.onlyLocal}，仅 Nacos ${totals.onlyNacos}，`
  + `值不同 ${totals.valueDiff}，白名单忽略 ${totals.ignored}。`,
);
console.log('说明：「仅 Nacos」是生产独有配置，不算失败；「仅本地」和「值不同」才是漂移。');

const driftCount = totals.onlyLocal + totals.valueDiff;
if (failed) {
  console.error('[x] 检查未完成（见上方错误），按失败处理。');
  process.exit(1);
}
if (driftCount === 0) {
  console.log('[+] 未发现未列入白名单的配置漂移。');
  process.exit(0);
}
if (strict) {
  console.error(`[x] 发现 ${driftCount} 处配置漂移（--strict）。`);
  console.error('    要么把 Nacos 配置补齐/对齐，要么在 scripts/config-drift-whitelist.json 说明原因。');
  process.exit(1);
}
console.log('[i] 当前是报告模式，不阻断 CI；修复或加白名单后可用 --strict 收紧。');
process.exit(0);
