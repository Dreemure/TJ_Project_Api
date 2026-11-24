#!/usr/bin/env node
// =============================================================================
// 由 docker/nacos/ 生成 k8s 的 nacos-config-source ConfigMap。
//
// 为什么要有这个脚本：
//   同一个 Nacos 配置原来存在**两份**——docker/nacos/*.yaml 一份，k8s/infra/
//   platform-config.yaml 里内嵌的 ConfigMap 副本一份。两份靠人同步，必然漂移：
//   改了一份忘了另一份，本地导入的配置和集群里初始化出来的配置就不一样，
//   而表现只是"某个开关在集群里怎么配都不生效"，极难排查。
//
//   现在以 docker/nacos/ 为唯一事实来源，本脚本生成 ConfigMap，CI 用 --check 卡住漂移。
//
// 用法：
//   node scripts/generate-nacos-configmap.mjs            # 重新生成
//   node scripts/generate-nacos-configmap.mjs --check    # 只校验（CI 用），不一致则退出 1
//
// 注意：import-nacos.ps1 也在这个 ConfigMap 里 —— k8s 的 init Job 直接把它挂到
// /nacos 下执行，它不属于"配置"，但必须一起打包，否则 Job 找不到脚本。
// =============================================================================

import { readFileSync, readdirSync, writeFileSync, existsSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const sourceDir = join(repoRoot, 'docker', 'nacos');
const targetFile = join(repoRoot, 'k8s', 'infra', 'nacos-config-source.yaml');

const HEADER = `# =============================================================================
# 本文件由 scripts/generate-nacos-configmap.mjs 生成，**请勿手工编辑**。
#
# 事实来源是 docker/nacos/ 下的文件：
#   - *.yaml / *.json  → Nacos 配置（dataId 就是文件名）
#   - import-nacos.ps1 → k8s init Job 挂载执行的导入脚本
# 改完源文件后执行：node scripts/generate-nacos-configmap.mjs
# CI 会用 --check 校验，生成物与源文件不一致时直接失败。
# =============================================================================
`;

/** 与 import-nacos.ps1 的筛选规则保持一致：只要 yaml/json，排除 application*。 */
function sourceFiles() {
  const files = readdirSync(sourceDir)
    .filter((name) => /\.(ya?ml|json)$/i.test(name))
    .filter((name) => !name.startsWith('application'))
    .sort();

  if (files.length === 0) {
    throw new Error(`docker/nacos 下没有找到任何 .yaml/.json 配置：${sourceDir}`);
  }
  // init Job 需要这个脚本，必须一起进 ConfigMap
  if (!existsSync(join(sourceDir, 'import-nacos.ps1'))) {
    throw new Error('缺少 docker/nacos/import-nacos.ps1（k8s init Job 依赖它）');
  }
  return [...files, 'import-nacos.ps1'];
}

/**
 * 把文件内容变成一个 YAML 字面块。
 *
 * 末尾换行要精确：YAML 的 `|` 会保留一个换行，`|-` 会剥掉。
 * 如果源文件末尾有换行却用 `|-`，Nacos 里的内容就比本地少一个字节 —— 不致命，
 * 但会让"回读校验"看起来对不上，属于最容易浪费时间的假故障。
 */
function toBlock(content) {
  // 统一成 LF：ConfigMap 里的换行不影响 Nacos 存储，但能避免 Windows 工作副产物进入 diff
  const normalized = content.replace(/\r\n/g, '\n');
  const keepTrailingNewline = normalized.endsWith('\n');
  const body = keepTrailingNewline ? normalized.slice(0, -1) : normalized;
  const indicator = keepTrailingNewline ? '|' : '|-';
  const lines = body.split('\n').map((line) => (line.length === 0 ? '' : `    ${line}`));
  return { indicator, lines };
}

/**
 * k8s 版与本地导入版**并不完全相同**，这点很容易被忽略：
 *
 * 1. 网关路由要把 `lb://服务名` 改写成 `https://服务名:端口`。
 *    原因是 k8s 里 Pod IP 不在服务证书的 SAN 里，而 `<服务名>` 这种 Service DNS 名在 ——
 *    用 `lb://` 会让网关拿 Pod IP 去连 TLS 端口，握手直接失败于主机名校验。
 *    （本地导出时保留 `lb://`，那里证书 SAN 带了 127.0.0.1，且 Nacos 会回传 secure 标记。）
 * 2. Knife4j 的自动聚合只认 `lb://` 路由，改写之后要手工列出文档地址。
 *
 * 这段逻辑原来在 k8s/generate-platform-config.ps1 里；搬到这里是为了让
 * "Nacos 配置" 这一块能独立生成、独立校验（CI 里不需要 mini 程序的数据库脚本）。
 */
function toKubernetesGateway(gatewayYaml, servicePorts) {
  const routePattern = /^([ \t]+)uri: lb:\/\/([a-z0-9-]+)(?:[ \t]+#.*)?\r?\n\1predicates: \[Path=(\/[a-z0-9-]+)\/\*\*\](?:[ \t]+#.*)?$/gm;
  const order = [];
  const seen = new Set();

  const rewritten = gatewayYaml.replace(routePattern, (_match, indent, service, prefix) => {
    const port = servicePorts.get(service);
    if (!port) {
      throw new Error(`网关路由引用了 ${service}，但它的 Nacos 配置里找不到 server.port`);
    }
    if (!seen.has(service)) {
      seen.add(service);
      order.push({ service, prefix });
    }
    return `${indent}uri: https://${service}:${port}\n${indent}predicates: [Path=${prefix}/**]`;
  });

  if (order.length === 0 || /^[ \t]+uri: lb:\/\//m.test(rewritten)) {
    throw new Error('有网关路由没能转换成 Kubernetes Service 地址（lb:// 仍然存在），请检查网关配置格式');
  }

  const knife4j = [
    'knife4j:',
    '  gateway:',
    '    enabled: true',
    '    strategy: manual',
    '    routes:',
    ...order.flatMap(({ service, prefix }) => [
      `      - name: ${service}`,
      `        service-name: ${service}`,
      `        url: ${prefix}/v3/api-docs`,
      `        context-path: ${prefix}`,
    ]),
  ].join('\n');

  return rewritten.replace(/^knife4j:\n(?:[ \t]+[^\n]*\n)+/m, `${knife4j}\n`);
}

/** 各服务自己的 HTTP 端口，用于把 lb:// 改写成 https://服务名:端口。 */
function servicePorts(contents) {
  const ports = new Map();
  for (const [name, content] of Object.entries(contents)) {
    if (!name.endsWith('-service.yaml')) continue;
    const service = name.slice(0, -'.yaml'.length);
    const match = /^server:\r?\n  port: (\d+)\s*$/m.exec(content);
    if (match) ports.set(service, match[1]);
  }
  return ports;
}

function render() {
  const files = sourceFiles();
  const contents = {};
  for (const name of files) {
    // 统一成 LF 再做变换：仓库里这些文件是 CRLF，而下面的正则按 LF 行尾写，
    // 不先归一化的话 knife4j 那段会匹配不到（表现为"改写没生效"，但不报错）。
    contents[name] = readFileSync(join(sourceDir, name), 'utf8').replace(/\r\n/g, '\n');
  }

  // k8s 版网关配置：路由改成 Service DNS，并生成手工聚合的文档地址
  contents['gateway-service.yaml'] = toKubernetesGateway(
    contents['gateway-service.yaml'],
    servicePorts(contents),
  );

  const out = [HEADER.trimEnd(), 'apiVersion: v1', 'kind: ConfigMap', 'metadata:',
    '  name: nacos-config-source', '  labels:', '    app.kubernetes.io/part-of: tj', 'data:'];

  const order = [...files].sort((a, b) => a.localeCompare(b));
  for (const name of order) {
    const { indicator, lines } = toBlock(contents[name]);
    out.push(`  ${name}: ${indicator}`);
    out.push(...lines);
  }
  return `${out.join('\n')}\n`;
}

const rendered = render();
const checkOnly = process.argv.includes('--check');

if (checkOnly) {
  const existing = existsSync(targetFile) ? readFileSync(targetFile, 'utf8') : '';
  if (existing !== rendered) {
    console.error('[x] k8s/infra/nacos-config-source.yaml 与 docker/nacos/ 不一致。');
    console.error('    执行 node scripts/generate-nacos-configmap.mjs 重新生成后再提交。');
    process.exit(1);
  }
  console.log('[+] nacos-config-source.yaml 与 docker/nacos/ 一致。');
} else {
  writeFileSync(targetFile, rendered, 'utf8');
  console.log(`[+] 已生成 ${targetFile}`);
  console.log(`    来源：${sourceDir}（${sourceFiles().length} 个文件）`);
}
