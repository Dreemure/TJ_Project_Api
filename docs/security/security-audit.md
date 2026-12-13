# 安全基线审计

> **状态**：历史记录（审计基线，只读）
> **最后核对**：2026-12-13
> **适用**：安全基线审计留痕、平台硬限制与 2026-12 对象级授权复审；现行实现以 [spring-security-impl.md](spring-security-impl.md) 与 [security-hardening.md](security-hardening.md) 为准。

> 本审计原先针对内部 PKI + mTLS，那套机制已于 2026-11 整体移除，相关章节随之折叠，
> 历史在 git 提交里。
>
> 现在这里只记录两件事：**仍然成立的基线**（§1）与**平台层面的硬限制**（§2）。

---

## 1. 仍然成立的基线

| 项 | 实现位置 | 为什么算达标 |
| :-- | :-- | :-- |
| 网关**默认拒绝**未认证请求 | 白名单是枚举式（只放行明确列出的路径） | 比"黑名单式放行"安全得多 |
| 请求签名**全局强制**（带访问令牌的请求必须带 proof，无开关/白名单） | `DpopFilter`（`HIGHEST_PRECEDENCE + 10`） | 缺 proof 直接 401，见 [`request-signing.md`](request-signing.md) |
| 每服务独立数据库账号 | `docker/mysql/init-service-users.sh` + 各服务 Secret | 跨库拒绝，见 [`security-hardening.md`](security-hardening.md) §2 |
| 安全响应头 / CSP / HSTS | `tj.security.headers.*` | 默认开、策略写死在配置里 |
| 字段加密 + 盲索引 | `SensitiveFieldCrypto` | AES-GCM + HMAC，见 [`crypto-algorithms.md`](crypto-algorithms.md) |
| Redis 缓存值加密 | 同上 | 缓存里不留明文敏感字段 |
| 真实 Redis 联调（刷新轮换/锁定/限流） | `JwtIssuer`、`WebSessionService`、`LoginAttemptGuard`、`LoginRateLimitFilter`、`RefreshRateLimitFilter` | 2026-12-12 在 kind 的真实 Redis（`tj-redis`，非 mock）用测试账号 `13900000001` 验过 8 项：refresh 正常轮换、旧 refresh 重放撤销**当前会话**并 401；30 秒宽限内重放返回同一对 token（审计 `refresh_replay_grace`）；超宽限重放 401 但不撤销会话（审计 `refresh_reused`，与首项语义不同）；连续 5 次密码错锁 5 分钟、到期恢复；登录 30 次/分/IP、刷新 12 次/分/Cookie、60 次/分/IP 均返回 429（auth 返回 429 + `R` 信封，网关透传）。会话语义见 [spring-security-impl.md](spring-security-impl.md) §1.3 |

---

## 2. 平台层面的硬限制（这节结论没变）

**客户端证书在浏览器和小程序里都不可用**，所以 mTLS 这条路对"用户端 → 网关"根本不成立：

- `uni.request` / `wx.request` 参数表里**没有客户端证书入口**；唯一相关的 `sslVerify`
  是校验**服务器**证书，且仅 App 安卓端支持。
- `uni.configMTLS` 接受证书**文件路径**，面向 App / 鸿蒙；小程序没有可访问的证书文件系统，
  网络层由微信客户端原生实现、不暴露 TLS 层。
- 浏览器同理：客户端证书由浏览器托管，JS 无法指定（需用户手动导入）。

**因此小程序端的等价防护是：**

| 目标 | 做法 | 落地情况 |
| :-- | :-- | :-- |
| 确认连的是真服务器 | HTTPS + 证书固定 | ⏳ 未做 |
| 确认请求来自合法客户端 | token（登录换 JWT） | ✅ 已实现 |
| 报文不可篡改 + 防重放 | —— | ⚠️ 小程序端刻意不做：不暴露证书/密钥固定能力，且报文完整性已由 HTTPS 保证，再叠一层只是把密钥搬进不加密的 Storage。论证见 [`request-signing.md`](request-signing.md) |

一句话：**mTLS 在用户端做不到，防护落到 token + HTTPS（+ 可选的证书固定）。**
这不是妥协，是移动端/浏览器的标准做法 —— 客户端证书在不可信设备上本就不成立。

---

## 3. 本次审计未覆盖的范围（如实说明）

- **未做渗透测试**：这是基于配置与代码的静态审查，不是攻击性测试。
- **依赖扫描只到"有 CI 步骤"这一层**：实际告警的处置节奏没有审计。
- **数据面加密未作为基线**：MySQL/Redis/RabbitMQ 的 TLS 已全部回到明文，
  需要时自己按 [`configuration.md`](../deployment/configuration.md) 配，不在本次审计结论里。

## 4. 对象级与角色授权（2026-12 复审）

本轮把"登录即可访问"的接口按模块过了一遍，结论与改动：

| 模块 | 接口 | 结论 |
| :-- | :-- | :-- |
| tj-trade | 订单、支付、退款、订单详情 | 已按归属校验（`OwnerGuard`）；退款详情拆分为用户/管理端两套路径 |
| tj-exam | 考试记录详情 | 已校验 `record.userId` 与当前用户一致，越权返回 `ForbiddenException` |
| tj-learning | 笔记、互动问题 | 更新/删除均校验 `userId` |
| tj-aigc | 会话历史、详情、反馈 | 全部以 `CurrentUser` 绑定，无跨用户入口 |
| tj-user | `GET /v2/users/{id}`、`/ids`、`/{id}/type` | 原为登录即可访问；已收紧为 `hasRole('STAFF')` |
| tj-user | `GET /v2/users/list` | 放行匿名（网关白名单）；非员工请求只返回 `id/name/icon/intro/type` 脱敏名片，员工返回完整资料 |
| tj-media | `DELETE /v2/files/{id}`、`/v2/medias/{mediaId}`、`/v2/medias` | 原无授权；已补 `user_id` 归属：员工可删全部，其他用户只能删自己的，无归属（NULL）的仅员工可删（`FileAccessGuard`） |
| tj-course | 课程管理端：基础信息、章节、题目、教师、上下架、删除 | 新增 `CourseAccessGuard`：员工可管理全部；教师仅限自己的课程（草稿创建人 / 草稿关联教师 / 已发布关联教师）。`see=1` 的查看接口不受限 |
| tj-message | 短信模板、通知任务、通知模板、短信平台管理写接口 | 原为登录即可访问；已收紧为 `hasRole('STAFF')` |
| tj-pay | 支付渠道 `POST/PUT /v2/pay-channels` | pay-service 无 SDK/方法级安全，由网关 `sensitive-paths` 收紧为员工；服务内已显式 `permitAll`（Boot 4.1 默认链会拦全部请求，2026-12-12 实测匿名 401 + `WWW-Authenticate: Basic`，见 [spring-security-impl.md](spring-security-impl.md) §2.3⑤）；回调与下单接口不动 |

> **tj-media 已补 user_id 归属（2026-12）**：`file`、`media` 两张表新增 `user_id bigint NULL` 与索引 `idx_user_id`；上传/登记时写入当前登录用户 id，删除时员工可删全部、其他用户只能删自己的、`user_id` 为 NULL 的仅员工可删（`FileAccessGuard`）。
> 旧数据保持 NULL、不回填；点播回调先建的行、拿不到登录用户的内部上报也落 NULL，均按"无法判定归属"处理，只有员工可删。`db/schema.sql` 是建库脚本，已有数据的库需自行 `ALTER TABLE file/media ADD COLUMN user_id ...` 并补索引。
>
> **tj-course 的已知限制**：课程列表（`/v2/courses/page`）返回全部课程的元数据，没有按教师过滤；教师不能编辑别人的课程，但能看到列表。若要把列表也收成"教师只看自己的"，需要在查询里按草稿/正式教师关联过滤。
>
> **tj-course 未动的部分**：课程评价等接口不在本次范围（分类管理已补 `hasRole('STAFF')`）。
>
> **空角色规则（2026-12 收紧）**：权限表里"配了路径但没分配任何角色"的规则，网关不再按"登录即可访问"处理，而是一律拒绝（`PrivilegeRule.allows`）；`db/schema.sql` 的 `role_privilege` 种子同时清理了 4 条指向已不存在 privilege 的历史残留。

tj-user 与 tj-media 增加了"注解护栏"测试（反射断言 `@PreAuthorize`），并为 `/v2/users/list` 增加了脱敏投影测试；tj-media 删除接口只拦匿名（`isAuthenticated()`），归属校验由 `FileAccessGuard` 的单测覆盖，防止后续重构把它们丢掉。

---

## 5. 安全事件落库、查询与告警（2026-12）

### 5.1 事件链路

| 事件 | 产生位置 | 落库方式 |
| :-- | :-- | :-- |
| `login_failed` / `login_succeeded` | tj-auth（`AuthenticationEventListener`） | 进程内 `SecurityAuditListener` → `SecurityAuditLogWriter` 队列 → 批写 |
| `login_locked` / `rate_limited` | tj-auth（登录守卫、限流过滤器） | 同上 |
| `refresh_rejected` / `refresh_reused` / `refresh_replay_grace` | tj-auth（刷新令牌） | 同上 |
| `forbidden` | tj-gateway 权限判定 | Redis Stream `audit:events` 发布，auth 消费后落库 |

网关是 WebFlux 且没有数据源，`forbidden` 不能直接写库：发布到 Redis Stream（`XADD`），auth 侧用消费组 `audit-writers` 消费（`XREADGROUP`），**DB 写入成功后才 `XACK`**；写失败的消息留在 pending，超过 `pending-idle-seconds` 由同组消费者 `XCLAIM` 重试。Stream 由网关在发布时按 `max-len` / `trim-every` 用 `XTRIM MAXLEN ~ N` 粗粒度裁剪，避免无限增长。

写入路径是旁路：`SecurityAudit` 发布事件时逐个 try/catch，监听器异常只打 `WARN`，不影响登录/刷新/鉴权主流程；writer 队列满时丢弃并累加 `security.audit.events.dropped`，DB 批量写失败只记 `ERROR` + `security.audit.persist.failures`，请求照常返回。

### 5.2 表结构

`db/schema.sql` 中 `tj_auth.security_audit_log`：

| 列 | 类型 | 说明 |
| :-- | :-- | :-- |
| `id` | bigint PK AUTO_INCREMENT | 主键 |
| `event` | varchar(64) | 事件类型，见 5.1 |
| `account` | varchar(128) | 账号，已脱敏（手机号前 3 后 4；过短直接 `***`） |
| `detail` | text | JSON 详情，密码/token 等键值替换为 `***`，上限 2000 字符 |
| `ip` | varchar(45) | 客户端 IP（支持 IPv6） |
| `user_agent` | varchar(512) | User-Agent，可空 |
| `created_at` | datetime | 事件时间，默认当前时间 |

索引：`idx_event_created_at(event, created_at)` 支撑事件 + 时间过滤；`idx_created_at(created_at)` 支撑保留期清理。

> 既有库需手工执行建表语句；`db/schema.sql` 是建库脚本，不会自动迁移。

### 5.3 保留期

`SecurityAuditLogCleaner` 按 cron 清理 `created_at < now - days` 的数据：默认每天 `03:30`、保留 `30` 天、每批 `1000` 行、单轮最多 `100` 批（防止一次删太多锁表）。整体 try/catch，失败只 `WARN`，下一轮继续。

配置项（`tj.audit.retention.*`，均可用环境变量覆盖）：

| 键 | 默认 |
| :-- | :-- |
| `days` | `30` |
| `cleanup-cron` | `0 30 3 * * ?` |
| `batch-size` | `1000` |
| `max-batches-per-run` | `100` |

### 5.4 查询接口（管理端）

`GET /v2/audit-logs`，方法级 `@PreAuthorize("hasRole('ADMIN')")`；经网关为 `GET /auth/v2/audit-logs`。

| 参数 | 说明 |
| :-- | :-- |
| `pageNo` / `pageSize` | 页码（默认 1）/ 每页条数（默认 20） |
| `event` | 精确匹配事件类型 |
| `startTime` / `endTime` | `yyyy-MM-dd HH:mm:ss`，左闭右开区间 |

返回 `PageDTO`：`{ total, pages, list }`，`list` 项含 `id/event/account/detail/ip/userAgent/createdAt`。`detail` 原样返回已脱敏的 JSON 字符串。

### 5.5 指标与告警建议

Micrometer counter（auth 与 gateway 都注册，Prometheus 抓取后自动转下划线）：

| 指标 | 标签 | 含义 |
| :-- | :-- | :-- |
| `security.audit.events` | `event` | 各类安全事件累计数 |
| `security.audit.persist.failures` | 无 | 批写 DB 失败次数 |
| `security.audit.events.dropped` | 无 | 队列满丢弃事件数 |

告警规则建议（示例阈值需按业务量校准）：

```promql
# 失败登录突增：5 分钟 > 20 次/秒（按账号或 IP 拆分时给 event 再加 account 标签）
sum(rate(security_audit_events_total{event="login_failed"}[5m])) > 20

# 刷新令牌重放：10 分钟内出现任何一次
sum(increase(security_audit_events_total{event="refresh_reused"}[10m])) > 0

# 越权拒绝突增：5 分钟 > 10 次/秒
sum(rate(security_audit_events_total{event="forbidden"}[5m])) > 10

# 审计链路自身异常
sum(increase(security_audit_persist_failures_total[10m])) > 0
sum(increase(security_audit_events_dropped_total[10m])) > 0
```

> 当前 Actuator 只暴露 `health,info`。要采集这些指标，需在部署配置中把 `management.endpoints.web.exposure.include` 增加 `prometheus` 并配置 Prometheus 抓取；指标本身注册在 Micrometer `MeterRegistry`，不影响现有端点。

### 5.6 配置

| 前缀 | 服务 | 关键项 |
| :-- | :-- | :-- |
| `tj.audit.writer` | auth | `queue-capacity`(2000)、`batch-size`(200)、`flush-interval-ms`(2000) |
| `tj.audit.redis` | auth | `enabled`、`stream-key`(`audit:events`)、`group`(`audit-writers`)、`batch-size`、`block-timeout-ms`(200)、`poll-interval-ms`(1000)、`pending-idle-seconds`(120) |
| `tj.audit.redis` | gateway | `enabled`、`stream-key`、`max-len`(10000)、`trim-every`(100) |

Redis 不可用时：auth 的登录类事件走本地队列仍可落库；网关的 `forbidden` 发布失败只记日志（首次和每 100 次一条），不阻断请求，但会丢该事件 —— 这是"网关无数据源、又不引入新中间件"下的已知取舍。

### 5.7 已知限制

- `detail` 脱敏是**键名黑名单**（password/token/authorization/cookie/secret 等），调用方新拼的私有字段若含敏感值需同步补充规则；不要往 detail 里塞整个请求体。
- 同一消费组内按 consumer 名分实例；实例长期下线后其 pending 消息会由其他实例 `XCLAIM`（`pending-idle-seconds` 之后），不会永久卡住。
- 审计写入是旁路，**不提供事务一致性**：DB 故障期间的事件会丢，只保证主流程可用与失败可见（counter + 日志）。
