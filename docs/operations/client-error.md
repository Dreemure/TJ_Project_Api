# 前端错误上报（client_error_log）

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：`tj-auth` 前端错误上报接口、匿名入口限流、保留期清理任务与 Prometheus 表规模指标。

> 范围：`tj-auth` 的 `POST/GET /v2/client-errors`、表 `tj_auth.client_error_log`、保留期清理任务与表规模指标。
> 相关：匿名入口的鉴权与限流总览见 [authentication.md](../security/authentication.md)、[限流](../architecture/resilience.md)；审计日志保留期是同构实现，见 [security-audit.md](../security/security-audit.md)。

## 1. 接口行为

| 方法 | 路径 | 鉴权 | 说明 |
| :-- | :-- | :-- | :-- |
| `POST` | `/v2/client-errors` | 匿名（在 `tj.auth.exclude-path` 白名单） | `application/json` 入口 |
| `POST` | `/v2/client-errors` | 匿名 | `text/plain` 入口，解析其中的 JSON 字符串，专供 `navigator.sendBeacon`（避免跨域预检） |
| `GET` | `/v2/client-errors` | `system:error:view` 或 `ADMIN` | 管理端分页查询，经网关为 `GET /auth/v2/client-errors` |

上报请求会尝试保存错误。

- `app` 只允许 `portal` / `admin`，其他值静默丢弃；
- `message` / `stack` / `url` / `user_agent` 分别按 `500` / `4000` / `255` / `255` 字符截断；
- 无论成功、被限流、`app` 非法还是写库失败，一律返回 `204`，不回显原因（避免上报失败再次触发前端错误上报，也避免暴露表结构）。

## 2. 匿名接口的放大风险

这是整个链路里唯一"无需登录即可写库"的入口，必须按放大器来对待：

- **免费写库**：匿名脚本可以直接刷，每次请求最多落一条约 5KB 的记录（`message` 500 + `stack` 4000 + 两个 255 的短字段）；
- **单 IP 上限仍然可观**：`30 条/分钟` → 约 `4.3 万条/天`，按单行 5KB 粗算约 `200MB/天`（满速下的量级估算，不是实测值）；
- **IP 不是强身份**：换代理 / 僵尸网络可以绕过按 IP 的限流；NAT 后的正常用户则共享额度；
- **表无上限**：没有保留期时 `client_error_log` 会无限增长，拖慢 `GET` 查询、备份和 DDL。

## 3. 当前缓解

| 层次 | 手段 | 位置 |
| :-- | :-- | :-- |
| 接收条件与响应 | 只接收 `portal` 或 `admin` 的错误，长字段会截断。遇到异常也返回 204。 | `ClientErrorLogController`、`ClientErrorLogServiceImpl` |
| 限流 | 同一 IP 每分钟最多 `30` 条（Redis 固定窗口，key 前缀 `tj:auth:rl:client-error:ip:`），超限静默丢弃 | `RefreshRateLimiter` |
| 保留期 | 每天按 cron 删除 `created_at < now - retention_days` 的行，默认保留 `30` 天 | `ClientErrorLogCleaner` |
| 总量指标 | `tj.client.error.rows`（表行数）、`tj.client.error.cleanup.deleted`（累计删除行数） | `ClientErrorLogMetrics` |

限流的已知边界：Redis 不可用时限流器**按放行处理**（`RefreshRateLimiter.allow` 捕获异常返回 `true`），即 Redis 故障期间匿名写入口失去速率保护，已保存的上报记录仍按保留期清理。这是"限流故障不阻断匿名上报"的取舍，不是遗漏。

## 4. 保留期与清理任务

`ClientErrorLogCleaner` 复用 `@Scheduled`（项目统一用 Spring 调度，`AuthApplication` 上有 `@EnableScheduling`）：

- **触发方式**：cron，默认每天 `03:45`；`cron` 只在到达下一次触发点时才执行，**应用启动阶段不执行、不阻塞**；
- **删除条件**：`created_at < now - retention_days`（`retention_days <= 0` 时按 `1` 天计算，保留最近一天的数据）。
- **分批**：每批 `batch_size` 行（`DELETE ... LIMIT`），单轮最多 `max_batches_per_run` 批，不满一批时提前结束，避免一次删太多锁表；
- **日志**：成功打 `INFO`，包含 `retentionDays`、`threshold`、`deleted`（本次实际删除行数）；失败只打 `WARN`，不抛出，下一轮继续；
- **索引**：`client_error_log` 已有 `idx_created_at(created_at)`，清理走该索引（见 `db/schema.sql`）。

配置项（`tj.client-error.*`，均可被环境变量覆盖）：

| 键 | 默认 | 说明 |
| :-- | :-- | :-- |
| `retention-days` | `30` | 保留天数 |
| `cleanup-cron` | `0 45 3 * * ?` | 清理 cron，6 段带秒 |
| `batch-size` | `1000` | 单批删除条数 |
| `max-batches-per-run` | `100` | 单轮最多删除批数 |
| `metrics-refresh-ms` | `300000` | 表行数指标刷新间隔（毫秒），默认 5 分钟 |

## 5. 总量指标

`ClientErrorLogMetrics` 注册到 Micrometer `MeterRegistry`：

| 指标 | 类型 | 含义 |
| :-- | :-- | :-- |
| `tj.client.error.rows` | Gauge | 表当前总行数，默认每 5 分钟刷新一次；清理任务结束后也会立即刷新 |
| `tj.client.error.cleanup.deleted` | Counter | 保留期清理累计删除的行数 |

Gauge 读的是本地缓存值，**Prometheus 抓取时不会触发 `COUNT(*)`**，避免抓取被慢查询拖住；刷新任务失败只 `WARN` 并保留上一次的值。刷新本身是精确 `SELECT COUNT(*)`，表很大时可以调大 `metrics-refresh-ms` 减少开销。

auth 的 `application.yaml` 已把 `prometheus` 放进 `management.endpoints.web.exposure.include`，部署侧只需配置 Prometheus 抓取 `/actuator/prometheus`。Prometheus 会转成下划线命名，Grafana / 告警可参考：

```promql
# 表规模走势
tj_client_error_rows

# 最近 24 小时清理掉了多少行（为 0 说明清理可能没跑或没有过期数据）
sum(increase(tj_client_error_cleanup_deleted_total[24h]))

# 告警示例：表规模超过 500 万行（阈值按实际量级校准）
tj_client_error_rows > 5e6
```

## 6. 验证

```powershell
# 只跑 tj-auth 及其依赖模块
.\mvnw.cmd -pl tj-auth -am test
```

清理逻辑的单测在 `tj-auth/src/test/java/com/tjxt/tjauth/Service/ClientErrorLogCleanerTest.java`（按保留期计算截止时间、分批、批数上限和异常处理）与 `ClientErrorLogMetricsTest.java`（Gauge/Counter），`deleteBefore` / `countAll` 到 Mapper 的参数透传在 `ClientErrorLogServiceImplTest.java`。

## 7. 尚未做的部分

以下都没有实现，列出来避免误判为已具备：

- 匿名上报没有签名 / 一次性 token，无法区分正常前端和脚本；按 IP 限流是唯一的速率约束；
- 没有按 `app` 或账号维度的配额，也没有前端采样；
- 表规模只做观察，没有硬上限（例如行数超阈值时拒绝写入）；
- 历史库如果是从旧结构升级而来，需确认有 `idx_created_at`；`db/schema.sql` 是建库脚本，不会自动迁移既有库。
