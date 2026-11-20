import { execFileSync } from 'node:child_process';
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';

const gatewayConfig = readFileSync(new URL('../docker/nacos/gateway-service.yaml', import.meta.url), 'utf8');
const destination = new URL('../openapi/tj-api.openapi.json', import.meta.url);
const methods = new Set(['get', 'post', 'put', 'patch', 'delete', 'head', 'options', 'trace']);
const serviceRoutes = [...gatewayConfig.matchAll(
  /^\s*uri: lb:\/\/([a-z-]+)[^\r\n]*\r?\n\s+predicates: \[Path=(\/[a-z-]+)\/\*\*\]/gm,
)].map(([, service, prefix]) => ({ service, prefix }));
const excludedPathList = gatewayConfig.match(/^    exclude-path:\s*\r?\n((?:^      [^\r\n]*\r?\n|^\s*\r?\n)+)/m)?.[1];

if (!serviceRoutes.length || !excludedPathList) {
  throw new Error('无法从网关配置读取路由或免认证路径');
}

const publicRoutes = [...excludedPathList.matchAll(/^      - (?:(\*|[A-Z]+):)?([^\s#]+)/gm)]
  .map(([, method, path]) => {
    const segments = path.split('/').map((segment) => {
      if (segment === '*') return '[^/]+';
      if (segment === '**') return '.*';
      return segment.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    });
    const httpMethod = method === '*' || method === 'ANY' ? undefined : method?.toLowerCase();
    return { method: httpMethod, path: new RegExp(`^${segments.join('/')}$`) };
  });

const [context, namespace = 'tj'] = process.argv.slice(2);
const kubectlArgs = [...(context ? ['--context', context] : []), '-n', namespace];
function kubectl(args) {
  return execFileSync('kubectl', [...kubectlArgs, ...args], {
    encoding: 'utf8',
    maxBuffer: 8 * 1024 * 1024,
    timeout: 30_000,
  });
}

function readServiceDoc(service, port) {
  // 在网关 Pod 内复用现有 mTLS 客户端证书，私钥始终留在集群内。
  const request = `printf 'GET /v3/api-docs HTTP/1.0\\r\\nHost: ${service}\\r\\nConnection: close\\r\\n\\r\\n'`;
  const tls = [
    'openssl s_client -quiet -ign_eof -ignore_unexpected_eof -verify_return_error',
    `-verify_hostname ${service} -connect ${service}:${port}`,
    '-CAfile /app/keys/internal-ca.crt',
    '-cert /app/keys/gateway-service.crt -key /app/keys/gateway-service.key',
  ].join(' ');
  const response = kubectl(['exec', 'deployment/gateway-service', '--', 'sh', '-c', `${request} | ${tls} 2>/dev/null`]);
  const separator = /\r?\n\r?\n/.exec(response);
  if (!separator || !/^HTTP\/1\.[01] 200\b/.test(response)) {
    throw new Error(`${service} Springdoc 请求失败（${response.split('\n', 1)[0].trim()}）`);
  }
  const doc = JSON.parse(response.slice(separator.index + separator[0].length));
  if (doc.openapi?.split('.').slice(0, 2).join('.') !== '3.1' || !Object.keys(doc.paths ?? {}).length) {
    throw new Error(`${service} 未返回 OpenAPI 3.1 路径`);
  }
  return doc;
}

function qualifyRefs(value, prefix) {
  if (Array.isArray(value)) return value.map((entry) => qualifyRefs(entry, prefix));
  if (value === null || typeof value !== 'object') return value;

  return Object.fromEntries(Object.entries(value).map(([key, entry]) => {
    if (key === '$ref') {
      return [key, entry.replace(/^#\/components\/([^/]+)\//, `#/components/$1/${prefix}_`)];
    }
    return [key, qualifyRefs(entry, prefix)];
  }));
}

function describeLongValues(value) {
  if (Array.isArray(value)) return value.map(describeLongValues);
  if (value === null || typeof value !== 'object') return value;
  if (value.type === 'integer' && value.format === 'int64') {
    const { type, format, ...annotations } = value;
    return {
      ...annotations,
      oneOf: [
        { type, format },
        { type: 'string', pattern: '^-?[0-9]+$' },
      ],
    };
  }
  return Object.fromEntries(Object.entries(value).map(([key, entry]) => [key, describeLongValues(entry)]));
}

function describeGatewaySuccess(operation) {
  const response = operation.responses['200'];
  if (!response || response.$ref) return;
  const content = response.content ?? {};
  if (content['text/event-stream']) {
    content['text/event-stream'].schema = { type: 'string', description: '服务端发送事件（SSE）' };
    return;
  }
  const audioTypes = Object.keys(content).filter((type) => type.startsWith('audio/'));
  if (audioTypes.length) {
    for (const type of audioTypes) {
      content[type].schema = { type: 'string', format: 'binary' };
    }
    return;
  }

  const schema = content['application/json']?.schema ?? content['*/*']?.schema;
  if (!schema && Object.keys(content).length) return;
  response.content = {
    'application/json': {
      schema: {
        allOf: [
          { $ref: '#/components/schemas/GatewayResult' },
          { properties: { data: schema ? describeLongValues(schema) : { type: 'null' } } },
        ],
      },
    },
  };
}

const refreshCookies = {
  '/auth/v2/accounts/refresh': 'portalRefreshCookie',
  '/auth/v2/accounts/admin/refresh': 'adminRefreshCookie',
};
const sessionCookieResponses = {
  '/auth/v2/accounts/login': 'refresh',
  '/auth/v2/accounts/wx/login': 'refresh',
  '/auth/v2/accounts/refresh': 'refresh',
  '/auth/v2/accounts/logout': 'refresh',
  '/auth/v2/accounts/admin/login': 'admin-refresh',
  '/auth/v2/accounts/admin/refresh': 'admin-refresh',
  '/auth/v2/accounts/admin/logout': 'admin-refresh',
};

function addOperationSecurity(operation, method, path) {
  const cookie = refreshCookies[path];
  const publicRoute = publicRoutes.some((route) => (!route.method || route.method === method) && route.path.test(path));
  if (cookie) {
    const cookieName = cookie === 'portalRefreshCookie' ? 'refresh' : 'admin-refresh';
    operation.parameters = operation.parameters?.filter((parameter) => (
      parameter.in !== 'cookie' || parameter.name !== cookieName
    ));
    operation.security = [{ [cookie]: [] }];
  } else if (publicRoute) {
    operation.security = [];
  } else {
    operation.responses['401'] ??= { $ref: '#/components/responses/GatewayUnauthorized' };
    operation.responses['403'] ??= { $ref: '#/components/responses/GatewayForbidden' };
  }
}

const specification = {
  openapi: '3.1.0',
  info: {
    title: '天机学堂 Java 网关 API',
    version: '2.0.0',
    description: '从服务的 Springdoc 导出，路径已添加网关前缀。权限仍由网关与业务服务校验。超过 JavaScript 安全整数范围的 Long 可能以十进制字符串返回。',
  },
  servers: [{ url: 'http://localhost:10010', description: '本地网关端口转发' }],
  security: [{ bearerAuth: [] }],
  tags: [],
  paths: {},
  components: {
    securitySchemes: {
      bearerAuth: { type: 'http', scheme: 'bearer', bearerFormat: 'JWT' },
      portalRefreshCookie: { type: 'apiKey', in: 'cookie', name: 'refresh' },
      adminRefreshCookie: { type: 'apiKey', in: 'cookie', name: 'admin-refresh' },
    },
    schemas: {
      GatewayError: {
        type: 'object',
        properties: {
          code: { type: 'integer' },
          msg: { type: 'string' },
          requestId: { type: 'string' },
        },
      },
      GatewayResult: {
        type: 'object',
        required: ['code', 'msg'],
        properties: {
          code: { type: 'integer', description: '业务成功状态为 200' },
          msg: { type: 'string' },
          requestId: { type: 'string' },
        },
      },
    },
    responses: Object.fromEntries(Object.entries({
      GatewayUnauthorized: '未登录、会话已失效或令牌无效',
      GatewayForbidden: '当前账号没有执行此操作的权限',
    }).map(([key, description]) => [key, {
      description,
      content: { 'application/json': { schema: { $ref: '#/components/schemas/GatewayError' } } },
    }])),
  },
};

const workloads = JSON.parse(kubectl(['get', 'deployment,service', '-o', 'json'])).items;
const serviceDocs = new Map();
const disabledServices = new Set();

for (const { service, prefix } of serviceRoutes) {
  const deployment = workloads.find((item) => item.kind === 'Deployment' && item.metadata.name === service);
  if (service === 'pay-service' && deployment?.spec.replicas === 0) {
    disabledServices.add(service);
    continue;
  }

  if (!serviceDocs.has(service)) {
    const serviceResource = workloads.find((item) => item.kind === 'Service' && item.metadata.name === service);
    const httpPort = serviceResource?.spec.ports.find((item) => item.name === 'http')?.port;
    if (!httpPort) throw new Error(`${service} 没有名为 http 的 Service 端口`);
    serviceDocs.set(service, readServiceDoc(service, httpPort));
  }

  const routeName = prefix.slice(1);
  const doc = qualifyRefs(serviceDocs.get(service), routeName);
  specification.tags.push({ name: routeName, description: service });
  for (const [componentType, components] of Object.entries(doc.components ?? {})) {
    const combined = specification.components[componentType] ??= {};
    for (const [name, component] of Object.entries(components)) {
      combined[`${routeName}_${name}`] = describeLongValues(component);
    }
  }
  for (const [path, pathItem] of Object.entries(doc.paths)) {
    if (path.startsWith('/actuator') || path === '/error') continue;
    const gatewayPath = prefix + path;
    specification.paths[gatewayPath] = pathItem;
    for (const [method, operation] of Object.entries(pathItem)) {
      if (!methods.has(method)) continue;
      operation.tags = [routeName];
      operation.operationId = `${routeName}_${operation.operationId}`;
      addOperationSecurity(operation, method, gatewayPath);
      describeGatewaySuccess(operation);
      const sessionCookie = method === 'post' ? sessionCookieResponses[gatewayPath] : undefined;
      if (sessionCookie && operation.responses['200']) {
        const headers = operation.responses['200'].headers ??= {};
        headers['Set-Cookie'] = {
          description: `设置或清除 HttpOnly Cookie ${sessionCookie}`,
          schema: { type: 'string' },
        };
      }
    }
  }
}

if (disabledServices.size) {
  specification['x-disabled-services'] = [...disabledServices];
  specification.info.description += ' 可选的支付服务在默认集群停用，开启后重新导出即可纳入支付接口。';
}

mkdirSync(new URL('.', destination), { recursive: true });
writeFileSync(destination, `${JSON.stringify(specification, null, 2)}\n`);
console.log(`Java OpenAPI 已导出：${serviceDocs.size} 个服务，${Object.keys(specification.paths).length} 个网关路径`);
