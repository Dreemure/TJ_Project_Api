# 网关限流（Sentinel）

> 目标：把"无限流"这个缺口补上。**登录、验证码、支付下单**优先 ——
> 这三处分别对应暴力破解、短信轰炸（直接花钱）、脏数据。

## 一、为什么用 Sentinel 而不是网关自带的 RequestRateLimiter

Spring Cloud Gateway 自带 `RequestRateLimiter`（基于 Redis），但它：

- 规则**写死在配置文件里**，改一次要重启，没有可视化；
- 只能"按 key 限流"，做不了"按调用来源/热点参数"这类维度。

Sentinel 有 Dashboard、规则可持久化到 Nacos 动态生效、支持热点参数与熔断降级。
对**学习项目**来说，后者的心智模型（限流算法、熔断、规则持久化）更值得过一遍。

## 二、当前状态（本次已完成的接入）

接入前 Sentinel 在本项目是**"装了一半"**，核实结果如下：

| 部件 | 接入前 | 现在 |
|:--|:--:|:--|
| Dashboard 容器 `bladex/sentinel-dashboard:1.8.6` | ✅ 已有（`sentinel/sentinel`，宿主机 `:8858`） | ✅ |
| 网关限流适配器 `spring-cloud-alibaba-sentinel-gateway` | ✅ 已有 | ✅ |
| `sentinel-datasource-extension:1.8.9`（修 `NoClassDefFoundError`） | ✅ 已有 | ✅ |
| **`spring-cloud-starter-alibaba-sentinel`** | ❌ **缺** | ✅ **已补** |
| 网关 `spring.cloud.sentinel.*` 配置 | ❌ 缺 | ✅ 已加 |
| 限流规则 | ❌ 缺 | ✅ 已加（5 组 / 5 条） |
| 容器内 dashboard 地址 | ❌ 缺 | ✅ `SENTINEL_DASHBOARD=tj-sentinel:8858` |

### ⚠️ 那个"缺的 starter"是最值得记住的一点

`spring-cloud-alibaba-sentinel-gateway` **只带来限流适配器**
（`sentinel-spring-cloud-gateway-v6x-adapter`）和规则数据源支持，
**不包含** `spring-cloud-starter-alibaba-sentinel`。

而 `spring.cloud.sentinel.*` 的**属性绑定**、以及和 dashboard 心跳所需的
`sentinel-transport-simple-http` 都在那个 starter 里。所以缺它时的现象是：

> 配置写得好好的、不报错、也不生效。dashboard 里看不到应用，规则一条都拉不下来。

这类"**静默失效**"比报错难查得多。已用 `mvn dependency:tree` 确认补齐，
并确认补齐后**没有把 Servlet/Tomcat 拖进响应式网关**。

## 三、规则设计

### 3.1 为什么按"API 分组"而不是按路由 id

网关的默认资源名是**路由 id**（如 `auth-service` 那条路由）。但我们要限的是
"登录这一个接口"，而路由是**服务级**的 —— 按路由限会把该服务的所有接口一起限掉。

所以用 `gw-api-group` 定义**一组路径**，再用 `gw-flow` 对这一组限流。

### 3.2 规则清单（`docker/nacos/gateway-sentinel-flow.json`）

| 资源 | 路径 | 阈值 | 维度 | 依据 |
|:--|:--|:--|:--|:--|
| `login-api` | `/auth/v2/accounts/{login,admin/login,wx/login,refresh,admin/refresh}` | **10 QPS** | **按客户端 IP** | 正常人不可能每秒登录 10 次；按 IP 限可以挡住单机暴力破解与撞库，同时不影响大量正常用户 |
| `verify-code-api` | `/user/v2/users/verify-code` | **3 次 / 60 秒** | **按客户端 IP** | 短信是**直接花钱**的。同一 IP 每分钟 3 条足够正常使用（重试一次、换个手机号）。注：该接口本身在 TTL（5 分钟）内已有验证码时不重复发送，限流是第二道闸 |
| `pay-api` | `/pay/**` | 20 QPS | 全局 | 防脏数据与被脚本刷单 |
| `trade-api` | `/trade/**` | 30 QPS | 全局 | 同上，下单链路 |
| `read-api` | `/search/**`、`/course/**` | 300 QPS | 全局 | 防爬。阈值给得宽 —— 读接口限太死会误伤正常浏览 |

**关于 `login-api` 与 `verify-code-api` 的 `paramItem`**：它们的规则里带
`"paramItem": { "parseStrategy": 0 }`，`0` = **按客户端 IP**（`PARAM_PARSE_STRATEGY_CLIENT_IP`）。
这就是"热点参数限流" —— 每个 IP 各自计数，而不是全局共享一个配额。

> ⚠️ **`parseStrategy: 0` 取的是直连 IP**。如果网关前面还有 Nginx/LB，
> 拿到的是 LB 的 IP，**所有用户会被算成同一个来源**（一限全限）。
> 那种部署下必须改成按 `X-Forwarded-For` 解析（`parseStrategy: 2` + `fieldName: X-Forwarded-For`）。
> 本项目的网关是唯一入口，所以直连 IP 是对的。

### 3.3 字段名是从 jar 里核对的，不是凭记忆

Sentinel 的规则 JSON 字段名容易记错（比如 `burst` 不是 `burstCount`）。
本次直接从本地仓库的 `sentinel-api-gateway-adapter-common-1.8.9.jar` 里
用 `javap` 读出了真实定义：

| 类 | 关键字段/常量 |
|:--|:--|
| `GatewayFlowRule` | `resource`、`resourceMode`、`grade`、`controlBehavior`、`count`、`intervalSec`、`burst`、`paramItem`、`maxQueueingTimeoutMs` |
| `GatewayParamFlowItem` | `index`、`parseStrategy`、`fieldName`、`pattern`、`matchStrategy` |
| `ApiPathPredicateItem` | `pattern`、`matchStrategy` |
| `SentinelGatewayConstants` | `RESOURCE_MODE_CUSTOM_API_NAME=1`、`URL_MATCH_STRATEGY_EXACT=0`、`URL_MATCH_STRATEGY_PREFIX=1`、`URL_MATCH_STRATEGY_REGEX=2`、`PARAM_PARSE_STRATEGY_CLIENT_IP=0` |

规则文件里用到的取值含义：
- `grade: 1` → QPS 模式（0 是并发线程数）
- `resourceMode: 1` → 资源名是**自定义 API 分组名**（0 是路由 id）
- `controlBehavior: 0` → 快速失败（直接拒绝，不排队）
- `matchStrategy: 0` → 精确匹配；`1` → 前缀匹配

## 四、规则为什么能"重启不丢"

规则放在 `docker/nacos/gateway-sentinel-*.json`，由 `import-nacos.ps1` 导入 Nacos
（数据 id = 文件名）。网关通过 `spring.cloud.sentinel.datasource.*` 从 Nacos 拉取。

> **不配 datasource 的话规则只在内存里，重启即丢** —— 这是 Sentinel 默认行为的经典坑。
>
> 另外：`data-id` 必须与 Nacos 里的数据 id **完全一致**。对不上不会报错，
> 只表现为"规则怎么都不生效"。

## 五、怎么验证（本地）

```powershell
# 1. 起依赖（Nacos + MySQL + Redis + Sentinel Dashboard）
docker compose -f docker/docker-compose.yaml up -d tj-mysql tj-redis tj-nacos tj-sentinel

# 2. 导入配置（含 Sentinel 规则）
powershell -NoProfile -ExecutionPolicy Bypass -File docker/nacos/import-nacos.ps1

# 3. 起网关（本地跑时 dashboard 用 127.0.0.1:8858）
mvn -o -pl tj-gateway spring-boot:run

# 4. 打开 dashboard（sentinel / sentinel）
#    http://127.0.0.1:8858   左侧应出现 gateway-service
#    「流控规则」里应能看到 5 条 gw-flow 规则

# 5. 压一下登录接口，观察被限流（阈值 10 QPS / IP）
#    超过阈值时应返回 429，body 是 Sentinel 的 BlockException 信息
```

**预期现象**：第 11 个/秒的登录请求返回 `429 Too Many Requests`，
dashboard 的"实时监控"里能看到 pass/block 曲线。

## 六、已知限制（如实说明）

- **规则阈值为学习环境取值**：10 QPS / 3 次每分 这类数字是为了"能复现出效果"，
  不是压测得出的容量值。上生产前应按真实容量与业务特征重算。
- **未做集群限流**：当前是**单机内存**限流。网关多实例时，每个实例各自计数
  （总阈值 = 实例数 × 单机阈值）。要做全局精确限流需要 Sentinel 的集群流控
  （`sentinel-cluster-server`，依赖树里已有，但需要额外的 token server）。
- **未实测限流生效**：本次完成了配置、依赖、规则、语法与交叉校验，
  但**没有起容器实测**（需要 Nacos + MySQL + Redis + Dashboard 一起跑）。
  验证步骤见第五节，实测结果待补。
- **熔断降级未配**：只配了限流（`gw-flow`）。`degrade` 规则需要先有稳定的
  慢调用/异常比例基线，否则容易误熔断，故本次不做。

---

## 七、实测结果与实测中发现的两个真问题

> 本节是**在容器里真跑过**之后的结论（最小环境：MySQL + Redis + Nacos + Sentinel + auth + gateway）。
> 配置写得对 ≠ 能跑起来 —— 下面两条都是只有实测才会暴露的。

### 7.1 🔴 缺 `sentinel-datasource-nacos`：网关**启动直接失败**

接入时按文档配了 `spring.cloud.sentinel.datasource.*.nacos`，语法、层级、数据 id 全部核对无误，
结果网关**根本起不来**：

```
Error creating bean with name 'gw-flow-sentinel-nacos-datasource': Lookup method resolution failed
Caused by: NoClassDefFoundError: com/alibaba/csp/sentinel/datasource/nacos/NacosDataSource
```

原因与项目里早已记录的那条是**同一类坑**：
`spring-cloud-alibaba-sentinel-datasource` 把各家配置中心的数据源实现都标成 `<optional>true</optional>`，
**不会传递依赖**。所以"Nacos 数据源"必须显式引入 `com.alibaba.csp:sentinel-datasource-nacos`。

> **教训**：该依赖**已加入 `tj-gateway/pom.xml`**。
> 若以后新增别家数据源（Redis / Apollo / ZooKeeper / Consul），同样都要显式加对应 artifact。
> `mvn dependency:tree` 是确认这类"可选依赖"是否真在包里的唯一可靠手段。

### 7.2 🔴 被限流的请求返回 **500** 而不是 429

限流确实生效了（每轮恰好放行阈值个数），但被拦的请求返回 **HTTP 500「服务器内部错误」**。

根因：Sentinel 抛的是 `ParamFlowException`（`BlockException` 子类），
而网关的全局异常处理器 `GatewayExceptionHandler` **不认识它**，落到了"未知异常 → 500"的兜底分支。

**这不只是状态码难看**：

| 影响 | 说明 |
|:--|:--|
| 客户端行为错 | 500 意味着"服务坏了、别重试"；限流的正确语义是"稍后重试"。前端据此做退避重试会完全失效 |
| 监控误报 | 限流会被算进 5xx 错误率，把"我在保护自己"报成"我挂了" |
| 排查误导 | 运维看到 500 会去查服务健康，而真正的原因在限流规则上 |

已修：在 `GatewayExceptionHandler` 里加 `BlockException` 分支，返回 **429 Too Many Requests**（RFC 6585）
与可读提示「请求过于频繁，请稍后再试」。

### 7.3 实测输出（修复后）

```
并发 60 → HTTP 200 ×10（放行）  HTTP 429 ×50（限流）  "请求过于频繁，请稍后再试"
并发 30 → HTTP 200 ×10（放行）  HTTP 429 ×20（限流）
耗时 60~4488 ms（首轮含 Sentinel 规则加载）
```

每轮**恰好放行 10 个**，与 `login-api` 的阈值（10 QPS / 客户端 IP）完全一致 ——
说明"按客户端 IP 的热点参数限流"也真的在按 IP 计数（日志里能看到 `ParamFlowException: 172.18.0.1`）。

### 7.4 验证环境与清理

最小环境只起了 6 个容器（mysql / redis / nacos / sentinel / auth / gateway），
验证完已 `compose down -v --remove-orphans` 并删除拉取的镜像，无残留。
`docker-compose.mtls-verify.yaml` 是**临时验证覆盖文件**（打开 TLS/mTLS 并挂载证书），
配合 mTLS 验证使用；它不该留在仓库里当正式配置。
