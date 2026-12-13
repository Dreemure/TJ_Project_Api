#!/usr/bin/env node
// 检查 Markdown 相对链接与页内锚点是否存在。
// 用法：node scripts/check-docs-links.mjs [--json]
// 退出码：0 全部通过；1 存在失效链接；2 脚本错误。
import { readFileSync, existsSync, readdirSync, statSync } from 'node:fs';
import { dirname, join, resolve, relative, extname } from 'node:path';

const ROOT = resolve(import.meta.dirname, '..');
const SKIP_DIRS = new Set(['node_modules', 'target', 'dist', '.git', '.idea']);
const args = new Set(process.argv.slice(2));
const jsonMode = args.has('--json');

function walk(dir, out) {
  for (const name of readdirSync(dir)) {
    if (SKIP_DIRS.has(name)) continue;
    const full = join(dir, name);
    const st = statSync(full);
    if (st.isDirectory()) walk(full, out);
    else if (name.toLowerCase().endsWith('.md')) out.push(full);
  }
}

function slugify(text) {
  return text
    .trim()
    .toLowerCase()
    .replace(/<[^>]+>/g, '')
    .replace(/[`*_~]/g, '')
    .replace(/[\u0000-\u001f]/g, '')
    .replace(/[^\p{L}\p{N}\s-]/gu, '')
    .replace(/\s/g, '-');
}

const headingCache = new Map();
function anchorsOf(file) {
  if (headingCache.has(file)) return headingCache.get(file);
  const text = readFileSync(file, 'utf8');
  const set = new Set(['']);
  for (const line of text.split(/\r?\n/)) {
    const m = /^(#{1,6})\s+(.+?)\s*#*\s*$/.exec(line);
    if (m) set.add(slugify(m[2]));
  }
  headingCache.set(file, set);
  return set;
}

const linkRe = /(!?)\[([^\]]*)\]\(([^)\s]+)(?:\s+"[^"]*")?\)/g;
const refRe = /^\s{0,3}\[[^\]]+\]:\s*(\S+)/gm;

const files = [];
walk(ROOT, files);

const problems = [];
let checked = 0;

for (const file of files) {
  const text = readFileSync(file, 'utf8');
  const base = dirname(file);
  const targets = [];
  for (const m of text.matchAll(linkRe)) targets.push(m[3]);
  for (const m of text.matchAll(refRe)) targets.push(m[1]);

  for (const raw of targets) {
    if (!raw || /^(https?:|mailto:|tel:|data:|javascript:)/i.test(raw)) continue;
    const [pathPart, hashPart = ''] = raw.split('#');
    const targetPath = pathPart
      ? resolve(base, decodeURIComponent(pathPart))
      : file;
    checked++;
    if (!existsSync(targetPath)) {
      problems.push({ file: relative(ROOT, file), target: raw, reason: '目标不存在' });
      continue;
    }
    if (!hashPart) continue;
    if (extname(targetPath).toLowerCase() !== '.md') continue;
    const anchor = decodeURIComponent(hashPart).toLowerCase();
    const anchors = anchorsOf(targetPath);
    if (!anchors.has(anchor)) {
      problems.push({ file: relative(ROOT, file), target: raw, reason: '锚点不存在' });
    }
  }
}

if (jsonMode) {
  console.log(JSON.stringify({ ok: problems.length === 0, checked, problems }, null, 2));
} else if (problems.length) {
  for (const p of problems) console.log(`${p.file}: ${p.target} —— ${p.reason}`);
  console.log(`\n共检查 ${checked} 条链接，${problems.length} 条失效。`);
}

process.exit(problems.length ? 1 : 0);
