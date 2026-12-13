# 认证与鉴权说明（gateway / auth / microservice-sdk）

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：网关 / auth / 微服务 SDK 的认证与鉴权链路、token 设计、配置与排查；文末含小程序 Java 登录入口。

> 项目：`TJ_Project_Api`（Spring Boot 4.1.3 + Spring Cloud 2025.1.3 + Spring Security 7.1 + Java 25）
> 统一包名前缀：`com.tjxt.*`
> 本文说明"请求是怎么被认证与鉴权的、配置写在哪里、出问题怎么查"，与代码注释互为补充。
> 口径：2026-12-13，HEAD `272560a`；本文只写已生效的实现，未提交改动不纳入结论。

---

## 1. 职责分工（Spring Security 视角）

| 层次         | 模块                  | 关键 Spring Security 组件                                                                                                                         | 职责                                                                                                                                  |
| ------------ | --------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------- |
| 边缘（网关） | `tj-gateway`          | `SecurityWebFilterChain`（`GatewaySecurityConfig`）、`JwtAuthenticationFilter`、`ReactiveAuthorizationManager`（`PrivilegeAuthorizationManager`） | ① 白名单放行 ② JWT 验签（认证）③ 权限表校验"方法+路径 → 角色"（粗粒度鉴权）④ 注入 `user-info` 供下游消费 ⑤ 401/403 统一 JSON          |
| 认证服务     | `tj-auth`             | `SecurityFilterChain`（`SecurityConfig`）、`JwtAuthenticationFilter`、`AuthenticationManager`（`DaoAuthenticationProvider`）                       | ① 登录/刷新/登出（签发 token）② 保护 auth 自身的管理接口 ③ 动态"路径→角色"权限表的维护与缓存（`AuthUtils` + `AuthCheckAspect`）       |
| 业务服务     | `tj-microservice-sdk` | `UserContextAutoConfiguration` 提供的默认 `SecurityFilterChain` + `UserContextFilter`                                                             | ① 解析网关注入的 `user-info` 写入 `SecurityContext`/`UserContext` ② 提供 `ROLE_*` 与权限码 authority 供 `@PreAuthorize` 使用 ③ gRPC 调用透传用户信息 |

**分层原则**：网关只做"认证 + 粗粒度路径/角色鉴权"，数据级、业务规则的细粒度鉴权留在业务服务（`@PreAuthorize`），避免把业务规则堆到网关。

---

## 2. 端到端流程

### 2.1 登录

```
前端 POST /auth/v2/accounts/login 或 /auth/v2/accounts/admin/login
  └─► 网关白名单放行，StripPrefix=1 转发到 auth-service
auth-service: AccountServiceImpl
   1. `AuthenticationManager`（`DaoAuthenticationProvider`）通过 gRPC 调 user-service 校验账号密码；登录成功且散列为旧格式时回写 `{bcrypt}`
   2. 在 Redis 建立 Web 会话（管理端与门户都建；门户另有用户会话索引，用于查询和撤销设备）
   3. JwtIssuer 用 RSA 私钥签发 access token（30m）+ refresh token（7d，JTI 存 Redis）
   4. refresh token 写入 HttpOnly、SameSite=Lax Cookie（refresh / admin-refresh）
   5. 返回 access token（响应体），前端存放并放进 Authorization 头
```

### 2.2 带 token 访问业务接口

```
请求 Authorization: <access token>
  │
[JwtTokenVerifier] 用 auth 的 /jwks 公钥验签（RS256）→ LoginUserDTO（userId/roleId/roleName/type/perm 权限码）
  │  Web token 再查 Redis 会话及账号撤销时间，失效则返回 401
  │  失败 → 401 JSON：40101 token 已过期 / 40102 无效 token / 40100 认证服务不可用
  ▼
[PrivilegeAuthorizationManager]
  ├─ 权限表中没有该"方法+路径" → 已登录即放行
  └─ 有 → 校验 roleId 是否在允许集合 → 不在则 403
  ▼
[UserInfoRelayFilter] 剥离客户端伪造的 user-info，注入 Base64(JSON(LoginUserDTO))
  ▼
路由转发（Kubernetes Service DNS，HTTP，StripPrefix=1）→ 业务服务
  ▼
[UserContextFilter] 解 user-info → SecurityContext（ROLE_* + 权限码 authority）+ UserContext → @PreAuthorize / gRPC 透传
```

### 2.3 刷新与登出

| 操作       | 路径                               | 说明                                                                               |
| ---------- | ---------------------------------- | ---------------------------------------------------------------------------------- |
| 前台刷新   | `POST /auth/v2/accounts/refresh`       | 读 Cookie `refresh`，校验会话并消费旧 JTI |
| 管理端刷新 | `POST /auth/v2/accounts/admin/refresh` | 校验管理端会话，消费 `admin-refresh` 中的旧 JTI |
| 前台登出   | `POST /auth/v2/accounts/logout`       | 撤销当前 Portal 会话并清除 `refresh` |
| 管理端登出 | `POST /auth/v2/accounts/admin/logout` | 撤销当前管理端会话并清除 `admin-refresh` |
| 门户在线会话 | `GET /auth/v2/accounts/sessions` | 门户当前用户的全部服务端会话（索引 `auth:portal:user-sessions:{userId}`） |
| 门户撤销单端 | `DELETE /auth/v2/accounts/sessions/{sessionId}` | 撤销指定门户设备；撤销当前设备时同时退出 |
| 门户退出其他端 | `DELETE /auth/v2/accounts/sessions/others` | 保留当前会话，撤销该用户其他门户会话 |
| 门户退出全部端 | `DELETE /auth/v2/accounts/sessions` | 撤销该用户全部门户会话并退出当前设备 |
| 在线会话   | `GET /auth/v2/accounts/admin/sessions` | 管理端当前用户的全部服务端会话                                                      |
| 撤销单端   | `DELETE /auth/v2/accounts/admin/sessions/{sessionId}` | 撤销指定设备；撤销当前设备时同时清 Cookie                                           |
| 退出其他端 | `DELETE /auth/v2/accounts/admin/sessions/others` | 保留当前会话，撤销该用户其他管理端会话                                              |
| 退出全部端 | `DELETE /auth/v2/accounts/admin/sessions` | 撤销该用户全部管理端会话并退出当前设备                                              |

> 门户会话索引从本次改动起建立：升级前已登录的门户会话不会出现在设备列表里，重新登录后恢复。
>
> `refresh token` 不能被当作 access token 使用：令牌里带 `tokenType` 声明，网关与 auth 服务都会校验。
>
> 刷新端点按 IP 与 `refresh` Cookie 双维度限流（默认 60 秒 / 60 次 / 12 次），超限返回 HTTP `429` 与 `Retry-After` 响应头。IP 优先取网关注入的 `x-client-ip`，缺失时回落 `X-Forwarded-For` 首段 / `remoteAddr`。
>
> 登录端点另有两层：IP 每分钟 30 次（超限由过滤器直接返回 HTTP `429`）；同账号 5 分钟内失败 5 次后临时锁定——锁定由业务异常返回，受统一响应封装影响是 **HTTP 200 + body `code:429`**，不是 HTTP 429。

---

## 3. Token 设计（RS256）

| 声明          | 含义                                           | 消费方                                              |
| ------------- | ---------------------------------------------- | --------------------------------------------------- |
| `iss`         | 签发者（`tj.auth.jwt.issuer`，默认 `tj-auth`） | 网关（`tj.auth.jwt.issuer` 与之比对，留空则不校验） |
| `exp` / `iat` | 过期时间 / 签发时间                            | 验签方                                              |
| `userId`      | 用户ID                                         | 网关 → LoginUserDTO → 下游                          |
| `roleId`      | 角色ID（权限表按角色ID授权）                   | 网关鉴权                                            |
| `roleName`    | 角色代号（admin/teacher/student）              | 映射 `ROLE_ADMIN` 等                                |
| `perm`        | 权限码列表（按 `roleId` 从 `privilege.code` 查出，登录时快照） | 网关透传 → SDK 注入 `SimpleGrantedAuthority` |
| `type`        | 用户类型：1-员工 2-学员 3-老师                 | 映射 `ROLE_STAFF/ROLE_STUDENT/ROLE_TEACHER`         |
| `tokenType`   | `access` / `refresh`                           | 防止 refresh token 当 access 用                     |
| `jti`         | refresh token 的唯一ID（存 Redis，登出即失效） | auth 服务                                           |
| `loginScope`  | `admin` / `user`，区分 Web 登录端              | 网关、auth |
| `sessionId`   | Web 服务端会话 ID                             | 网关、auth |
| `authenticatedAt` | 首次认证时间（毫秒），刷新时保留            | 网关、auth |

`perm` 在登录时快照；角色-权限变更后，已签发的 access token 仍带旧码（最长 30 分钟），需要立即生效就让用户重新登录。

Admin 和 Portal 都采用一次性轮换，先在 Redis 原子消费旧 JTI，再签发新凭证。
前端使用同标签页共享 Promise，并在支持 Web Locks 的浏览器中串行处理多标签页刷新。
Web 会话的最长有效期从首次登录算起。密码、手机号、角色和账号状态变更后，Java 侧此前的 Web 会话需要重新认证。

小程序 Access Token 由 BFF 校验，受保护请求检查 Redis 会话归属和账号状态。
小程序刷新凭证重放会撤销整条会话。BFF 用独立的 RS256 密钥签发短期学员委托凭证，网关校验签发者 `tj-mp-gateway`、受众 `tj-gateway` 和学员权限。委托凭证 payload 带 `cnf.jkt`（BFF 进程内 EC P-256 公钥指纹），BFF 转发时逐请求附 DPoP proof，网关按 `DpopFilter` 校验 proof 与 `cnf` 一致。

Web 前端和 API 网关需使用同站点地址，以便浏览器随刷新请求发送 `SameSite=Lax` Cookie。

**角色口径统一**：`com.tjxt.tjcommon.Utils.RoleUtils` 是唯一映射入口（type/roleName → `ROLE_*`），
网关、auth 服务、SDK 三处共用，避免各写一份导致权限判断不一致。

---

## 4. 配置项

> Nacos 配置优先级高于各模块 `src/main/resources/application.yaml`。本地直接运行 auth 服务时请使用
> `--spring.profiles.active=local`，只有这个 profile 才会加载仓库内的开发密钥。

### 4.1 网关（`docker/nacos/gateway-service.yaml` + `tj-gateway/application.yaml`）

| 配置                                 | 说明                                                                                           |
| ------------------------------------ | ---------------------------------------------------------------------------------------------- |
| `tj.auth.exclude-path`               | 免认证白名单，支持 `/path` 与 `METHOD:/path` 两种 ant 风格写法                                 |
| `tj.auth.jwt.issuer`                 | 校验 token 的 issuer；留空则不校验（建议与 auth 保持一致后填写）                               |
| `tj.auth.jwt.public-key-path`        | 可选：本地公钥 PEM（`classpath:` 或 `file:` / 裸路径），配置后不再访问 auth 服务，适合单机调试 |
| `tj.auth.jwt.mp-public-key-path`     | BFF 委托公钥。未设置时网关拒绝小程序委托凭证 |
| `TJ_WEB_ALLOWED_ORIGINS`             | 逗号分隔的浏览器 Origin。默认只允许本地前端入口，生产必须覆盖为真实域名；`allow-credentials=true` 时不能用 `*` |
| `tj.auth.jwks.service-name`          | 公钥来源服务名（默认 `auth-service`，走服务发现）                                              |
| `tj.auth.jwks.uri`                   | 可选：直连 `/jwks` 地址（如 `http://127.0.0.1:10011/jwks`）                                    |
| `tj.auth.jwks.refresh-interval`      | 公钥刷新间隔（默认 10m，支持 auth 服务密钥轮换）                                               |
| （`kid` 自动派生）                     | JWT 头部与 `/jwks` 的 `kid` 由公钥 DER 的 SHA-256 前 16 字节生成：同一把钥匙稳定，换钥匙自动变化 |
| `tj.auth.privilege.enabled`          | 是否开启路径级鉴权（默认 true；置 false 则只认证不鉴权）                                       |
| `tj.auth.privilege.refresh-interval` | 权限表刷新间隔（默认 20s，先比对版本号）                                                       |
| `tj.auth.privilege.timeout`          | 读 Redis 超时（默认 3s，超时保留上一次快照）                                                   |
| `tj.auth.privilege.sensitive-paths`  | 敏感路径默认收紧：权限表未配置时也按"方法 + 前缀 → 角色"判断（课程管理写→员工/教师；用户、角色权限菜单、会话管理、媒资删除→员工；支付渠道管理 POST/PUT→员工；trade 订单详情读取/退款审批→员工） |

网关还需要 Redis 连接配置：`application.yaml` 已 import `optional:nacos:shared-redis.yaml`（`PrivilegeCache` 依赖）。

> 权限表里没有该路径的规则时：命中 `sensitive-paths` 的按默认角色收紧（拒绝会记 `forbidden` 审计），其余路径仍是"登录即可访问"。这是为了给漏配权限的新接口兜底。
>
> ✅ 两份 yaml 已于 2026-12-13 对齐（各 33 条）：新增 message/promotion/data/exam/learning 管理写接口、pay-channels、媒资删除、auth 管理端；`GatewaySensitivePathParityTest` 钉住两份一致，部署前无需再手工同步。

### 4.2 认证服务（`docker/nacos/auth-service.yaml` + `tj-auth/application.yaml`）

| 配置                                                        | 说明                                                         |
| ----------------------------------------------------------- | ------------------------------------------------------------ |
| `tj.auth.exclude-path`                                      | auth 自身的安全白名单（登录、刷新、`/jwks`、文档、actuator） |
| `tj.auth.jwt.private-key-path`                              | PKCS#8 私钥（签发）。生产环境必须由环境变量或挂载文件提供 |
| `tj.auth.jwt.public-key-path`                               | X.509 公钥（`/jwks` 暴露、验签 refresh token）。生产环境必须由环境变量或挂载文件提供 |
| `tj.auth.jwt.allow-default-key`                              | 是否允许缺少路径时加载 classpath 开发密钥，默认 `false`；仅 `local` profile 可开启 |
| `tj.auth.jwt.previous-public-key-path`                        | 轮换过渡期的上一把公钥；配置后旧 access/refresh token 仍可验签 |
| `tj.auth.jwt.issuer`                                        | 签发者，需与网关一致                                         |
| `tj.auth.jwt.token-ttl` / `refresh-ttl` / `remember-me-ttl` | 有效期（默认 30m / 7d / 7d）                                 |
| `TJ_AUTH_COOKIE_SECURE`                                    | `true` 强制加 `Secure`；`false`（默认）按请求是否为 HTTPS 自动判定，网关终止 TLS 时为 `https` |
| `tj.auth.refresh-limit.*` | 刷新端点限流：`enabled`、`window-seconds`、`ip-limit`、`cookie-limit`，默认 60 秒窗口、60 次/IP、12 次/Cookie；超限返回 429 与 `Retry-After` |
| `tj.auth.login-limit.*` | 登录端点限流：`enabled`、`window-seconds`、`ip-limit`、`fail-window-seconds`、`fail-limit`，默认 60 秒 / 30 次/IP，300 秒内 5 次失败锁定 |

auth 启动时会用一次签名和验签确认公钥、私钥匹配，并在日志中输出公钥指纹前 16 位。缺少密钥、密钥格式错误或两把钥匙不匹配时，服务直接启动失败。

> 签名算法固定 RS256（`java-jwt` 的 `Algorithm.RSA256`），不通过配置切换。
>
> 管理端接口的权限码现状见 §6.1：权限表已补 `code` 列，`tj-auth` 的 `RoleController`/`PrivilegeController`/`MenuController` 已切到 `hasAuthority`，其余模块仍是 `ROLE_*`；`SecurityAuditLogController` 仍用 `hasRole('ADMIN')`。

### 4.3 业务服务（SDK）

| 配置                   | 说明                                                                                                  |
| ---------------------- | ----------------------------------------------------------------------------------------------------- |
| `tj.auth.exclude-path` | 业务服务自己的额外白名单（SDK 已内置 `/error/**`、`/actuator/**`、`/v3/api-docs/**`、`/favicon.ico`） |

---

## 5. 白名单与路由前缀（容易踩坑）

本项目路由带前缀 + `StripPrefix=1`（见 `docker/nacos/gateway-service.yaml`），因此
**白名单里要写"经过网关的原始路径"，不是后端接口路径**：

| 后端接口（auth-service）  | 网关路径（白名单要写这个）     |
| ------------------------- | ------------------------------ |
| `/v2/accounts/login`         | `/auth/v2/accounts/login`         |
| `/v2/accounts/admin/login`   | `/auth/v2/accounts/admin/login`   |
| `/v2/accounts/refresh`       | `/auth/v2/accounts/refresh`       |
| `/v2/accounts/admin/refresh` | `/auth/v2/accounts/admin/refresh` |
| `/v2/accounts/logout`        | `/auth/v2/accounts/logout`        |
| `/v2/accounts/admin/logout`  | `/auth/v2/accounts/admin/logout`  |
| `/v2/jwks`                  | `/auth/v2/jwks`                   |

新增一个"免认证接口"的步骤：

1. 在 Nacos `gateway-service.yaml` 的 `tj.auth.exclude-path` 里加上**网关路径**（可带方法前缀，如 `POST:/course/courses/search`）；
2. 如果是 auth 服务自己的公开接口，同时加到 `auth-service.yaml` 的 `tj.auth.exclude-path`（**后端路径**，不带 `/auth` 前缀）；
3. 白名单只影响"是否需要登录"，不影响权限表：命中白名单的请求不会再做路径级鉴权。

---

## 6. 路径级鉴权（权限表）

**数据协议**（auth 服务写、网关读，常量见 `com.tjxt.tjcommon.Constants.AuthConstants`）：

| Redis                  | 内容                                                                                                                          |
| ---------------------- | ----------------------------------------------------------------------------------------------------------------------------- |
| Hash `auth:privileges` | field = `METHOD:/uri`（如 `GET:/users/{id}`），value = `PrivilegeRoleDTO` 的 JSON（含 `roles`：允许的角色ID集合、`internal`） |
| String `version`       | 权限版本号，每次权限变更 +1；网关据此判断是否需要重新拉取                                                                     |

**维护方式**：`tj-auth` 的 `PrivilegeController`/`PrivilegeServiceImpl`（新增/删除权限、绑定角色-权限）→ 每次变更整体覆盖 Hash 并 `version+1`。

**网关匹配规则**（`PrivilegeRule` + `PrivilegeRuleMatcher`）：

1. 先按方法匹配（权限带方法时必须一致，不带方法则不限方法）；
2. 再按 ant 路径匹配，候选路径有**两个**：网关原始路径与去掉第一段前缀的路径
   （`/user/users/1` 与 `/users/1` 都试，因此权限表里登记网关路径或后端路径都能命中）；
3. 命中规则后校验 `roleId`：`roles` 为空表示"登录即可访问"，否则必须在集合内；
4. 没有任何规则命中 → 只要求登录（与原项目"未配置权限即放行"一致）；
5. 多条命中时取先遍历到的一条（与老项目 `AuthUtil#findMatchPath` 行为一致）。

**降级行为**：Redis 不可用/超时 → 保留上一次快照并打 `WARN`；首次就不可用则快照为空 → 只认证不鉴权（不阻断业务，但也没有角色校验）。可用 `tj.auth.privilege.enabled=false` 显式关闭。

**与 `@PreAuthorize` 的分工**：网关管"这个角色能不能进这个接口"，业务服务管"这条数据这个人能不能动"。

### 6.1 权限码（`资源:动作`）现状

- **已生效范围**：`tj-auth` 的 `RoleController`、`PrivilegeController`、`MenuController` 共 22 处 `hasAuthority`；角色 1（admin）绑 6 个内部码 `role:view`/`role:manage`/`privilege:view`/`privilege:manage`/`menu:view`/`menu:manage`（`db/schema.sql:255-260`，`role_privilege` 41-46）。
- **链路**：登录时 `AccountServiceImpl.issueTokenPair()` 按 `roleId` 调 `PrivilegeMapper.selectCodesByRoleId()` 查 `privilege.code`，写入 token 的 `perm` 声明（常量 `AuthConstants.CLAIM_PERMISSIONS`）；网关验签后原样透传，SDK `UserContextFilter` 把它转成 `SimpleGrantedAuthority`。
- **未生效**：业务侧 38 处仍是 `ROLE_*`——tj-user 7、tj-message 8、tj-trade 6、tj-course 4、tj-promotion 4、tj-learning/exam/data 各 3（trade 为 ADMIN，其余 STAFF）；另有 auth 的 `SecurityAuditLogController` 1 处 ADMIN。网关路径规则也仍按 `roleId`，尚未改成按 `perm`。
- **边界**：权限码只到"资源:动作"，不含单条资源实例（订单归属等仍靠 `OwnerGuard`/`CourseAccessGuard`）；`perm` 是登录时快照，改角色-权限后旧 token 最多 30 分钟内仍带旧码。

### 6.2 安全审计现状

- **事件**：仍由 `SecurityAudit` 产生 8 类（登录成功/失败/锁定、限流、refresh 拒绝/重放/宽限、越权）；auth 进程内有界队列（2000 容量、批 200、2 秒）批量写 `security_audit_log`，网关无数据源，事件经 Redis Stream `audit:events`（消费者组 `audit-writers`）交给 auth 落库。
- **保留与脱敏**：`SecurityAuditSanitizer` 写库前脱敏；`SecurityAuditLogCleaner` 默认保留 30 天，每天 03:30 清理（批 1000、最多 100 批）。
- **指标与查询**：`security.audit.events`（按事件类型）、`security.audit.persist.failures`、`security.audit.events.dropped`；查询接口 `GET /auth/v2/audit-logs`，仍用 `hasRole('ADMIN')`。
- **告警**：截至 HEAD `272560a` 尚无告警规则与外部通道；P2 正在补 `login_failed` 突增（默认 300 秒窗口 10 次、冷却 60 秒）、`refresh_reused`、`forbidden`，相关实现仍在工作区，未提交前不计入现状。

---

## 7. 下游服务集成

- 网关注入的头：`user-info = Base64(JSON(LoginUserDTO))`（客户端自带的同名头会被**无条件剥离**，防止伪造）。
- SDK 自动配置（`tj-microservice-sdk` 的 `AutoConfiguration.imports`）：

| 自动配置                                  | 作用                                                                                  |
| ----------------------------------------- | ------------------------------------------------------------------------------------- |
| `UserContextAutoConfiguration`            | 注册 `UserContextFilter` + 默认 `SecurityFilterChain`（无状态、白名单、401/403 JSON） |
| `GrpcClientAutoConfiguration`             | 按"对应 Stub 是否存在"注册 8 个 `*GrpcClient`（缺通道不会启动失败）                   |
| `GrpcRelayAutoConfiguration`              | 注册 gRPC 用户信息透传拦截器（客户端 + 服务端）                                       |
| `RoleCacheConfig` / `CategoryCacheConfig` | 注册 Caffeine 缓存与 `RoleCache`/`CategoryCache`（依赖对应 gRPC 客户端）              |

- 业务代码里取当前用户：

```java
// 方式一：Spring Security 上下文（推荐，支持 @PreAuthorize）
@PreAuthorize("hasRole('TEACHER')")
public void saveCourse() { ... }

// 方式二：SDK 的 UserContext（仅 gRPC 透传场景需要）
LoginUserDTO user = UserContext.get();
Long userId = UserContext.getUserId();
```

---

## 8. 排查手册

| 现象                                       | 可能原因                                                                   | 处理                                                                                     |
| ------------------------------------------ | -------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------- |
| 所有请求 401 `认证服务暂不可用`            | 网关还没拿到 JWKS 公钥（auth 未启动/服务发现未就绪）                       | 看 `AuthFetchJwkThread` 日志；或配置 `tj.auth.jwt.public-key-path` 用本地公钥            |
| 401 `无效的 token`（token 明明是刚登录的） | issuer 不一致；网关公钥与 auth 私钥不配对；把 refresh token 当 access 用了 | 对齐 `tj.auth.jwt.issuer`；确认两边用同一对密钥；检查是否误传 refresh token              |
| 401 `token 已过期`                         | access token 过期                                                          | POST 对应端的刷新接口 |
| 登录接口也被拦（401）                      | 白名单路径写成了后端路径（少了 `/auth` 前缀）                              | 见第 5 节对照表                                                                          |
| 403 `无访问权限`                           | 权限表命中了该路径但当前角色不在允许集合                                   | 在 auth 服务后台给角色绑定该权限，或调整 `roles`                                         |
| 403 出现在以前能访问的接口                 | 权限表里新增/改动了该路径的规则                                            | 看网关日志"网关鉴权拒绝：... 规则=... 当前角色=..."                                      |
| 403 且其他接口正常（刚改过角色-权限）      | token 里的 `perm` 是登录时的快照                                           | 重新登录刷新权限码；见 §6.1                                                              |
| 角色权限为空（`@PreAuthorize` 总是不通过） | token 里没有 `type` 声明（旧 token）                                       | 重新登录获取新 token                                                                     |
| 权限改动后网关不生效                       | 版本号未变（权限写库但没刷新缓存）或超过 `refresh-interval`                | 确认 `PrivilegeServiceImpl` 走了 `refreshPrivilegeCache()`；等待一个刷新周期（默认 20s） |
| 下游拿不到用户信息                         | 请求没经网关（直连服务端口）或 `user-info` 被中间件丢弃                    | 只通过网关访问；确认 `UserInfoRelayFilter` 顺序在安全链之后                              |

---

## 9. 验证方式

单元测试（不依赖 Nacos/Redis/MySQL）：

```bash
mvn -pl tj-common,tj-microservice-sdk,tj-gateway,tj-auth test
```

| 测试类                                  | 覆盖内容                                                                        |
| --------------------------------------- | ------------------------------------------------------------------------------- |
| `tj-auth` `SpringSecurityAuthenticationTest` / `AccountServiceImplLoginTest` / `PhoneUserDetailsServiceTest` / `LegacyPasswordEncoderTest` / `AuthenticationAuditAlignmentTest` | `AuthenticationManager` 登录链路（成功/密码错/账号不存在/禁用/锁定）、gRPC 取用户、`{bcrypt}` 与裸 bcrypt 兼容、认证事件审计对齐 |
| `tj-auth` `JwtIssuerReuseTest` / `JwtKeyIdTest` / `JwkControllerTest` / `RefreshCookieWriterTest` / `DpopProofServiceTest` | refresh 重放与 30s 宽限、`kid` 派生、JWKS 发布、refresh Cookie 写入、DPoP proof |
| `tj-auth` `LoginAttemptGuardTest` / `LoginRateLimitFilterTest` / `RefreshRateLimitFilterTest` | 失败锁定、登录/刷新限流阈值与 429 响应                                           |
| `tj-auth` `SecurityAuditLogWriterTest` / `SecurityAuditLogCleanerTest` / `SecurityAuditSanitizerTest` / `SecurityAuditLogControllerTest` | 审计批写与队列降级、30 天清理、字段脱敏、查询接口                               |
| `tj-gateway` `JwtTokenVerifierTest` / `JwksPublicKeyProviderTest` | 合法/过期/篡改/issuer 不符/公钥未就绪/refresh 误用/角色映射，JWKS 拉取与失败重试 |
| `tj-gateway` `ExcludePathMatcherTest` / `GatewayWhitelistParityTest` | 白名单两种写法、方法限定、空白配置，本地枚举与 Nacos 白名单一致性                |
| `tj-gateway` `PrivilegeRuleMatcherTest` / `PrivilegeAuthorizationManagerTest` / `DpopFilterTest` | 权限表 JSON 解析、方法+路径匹配、路由前缀双候选、未配置权限即放行；DPoP 校验与 jti 防重放 |

`tj-common`、`tj-microservice-sdk` 的测试类分别见各自模块，命令已包含在 `mvn -pl` 列表里。

手工联调（顺序：Nacos → Redis/MySQL → auth 10011 → gateway 10010）：

```bash
# 1. 登录拿 token（网关路径，StripPrefix=1 转发到 auth 的 /v2/accounts/login）
curl -X POST http://localhost:10010/auth/v2/accounts/login \
     -H 'Content-Type: application/json' \
     -d '{"cellPhone":"13800000000","password":"123456"}'

# 2. 带 token 访问受保护接口
curl http://localhost:10010/user/v2/users/1 -H "authorization: <access token>"

# 3. 不带 token（应 401 JSON）
curl -i http://localhost:10010/user/v2/users/1

# 4. 公开接口（应 200）
curl http://localhost:10010/auth/v2/jwks
```

---

## 10. 已知限制 / 后续可做

1. 权限表按"角色ID"授权，还没有"角色代号"或"用户级"规则；权限码已补（§6.1），但只有 `tj-auth` 三个管理端控制器按码校验，其余模块仍是 `ROLE_*`；`internal` 字段目前不参与网关校验（与 auth 的 `AuthUtils` 行为一致）。
2. 网关鉴权依赖 Redis 可用；权限表在失败时保留旧快照，管理端会话校验则 故障时拒绝。
3. `tj.auth.jwt.algorithm` 这类"看起来可配"的配置项已移除，算法固定 RS256；如需 RS512，需同时改 `JwtIssuer` 与网关 `JwtTokenVerifier`。
4. 下游若直连服务端口（绕过网关），`user-info` 缺失即视为未登录——请把业务端口限制在内网。
5. 服务端会话覆盖管理端与门户 Web 登录；小程序委托凭证仍是自然过期的无状态短期 token（网关不查会话）。
6. 上线切换时，改造前签发的管理端 access token 没有 `loginScope/sessionId`；最长等待其 30 分钟自然过期，或要求管理员重新登录以进入会话管理模式。

---

## 小程序登录

> 实际小程序登录由 [TJ_Project_Mp_Api](../../../TJ_Project_Mp_Api/docs/architecture.md) 处理，再通过 Java 网关访问业务服务。本节保留 Java 登录入口的协议与排查细节，作为学习参考；它不是当前小程序的登录链路，也不影响 BFF 的实际登录链路。小程序侧的双层 token 与业务转发见该 BFF 架构文档，BFF 委托凭证的网关校验见 §3。

### 接口

`POST /auth/v2/accounts/wx/login`，网关已放行。请求字段：

| 字段 | 说明 |
| --- | --- |
| `type` | 3：code 登录；4：手机号登录 |
| `code` | `type=3` 必填，每次重新调用 `uni.login` 获取 |
| `phoneCode` | `type=4` 必填，来自 `getPhoneNumber` 回调 |
| `rememberMe` | 是否延长会话 |

成功时返回 access token，refresh token 写入 HttpOnly Cookie。

### 当前状态

- code 登录：Java 入口已实现 code2session，并按 `wx_openid` 查询已绑定的学生账号。未绑定账号会提示先完成手机号登录绑定。
- 手机号登录：Java 入口已接入 access_token 获取与服务端缓存，可调用微信手机号接口换取手机号。账号仍要求先存在于 user 表。
- 不凭 openid 自动注册。跨应用身份关联保留 `wx_unionid` 字段，后续可按开放平台账号策略扩展。

手机号登录成功后，带上 access token 的已登录用户可以调用 `POST /auth/v2/accounts/wx/bind`，提交新的 `code` 完成微信账号绑定。绑定前会检查 openid 是否已被其他账号占用；绑定成功后，下一次 code 登录可直接签发天机学堂会话。

### 配置与排查

配置 `tj.wx.miniapp.appid`、`tj.wx.miniapp.app-secret`，对应环境变量 `TJ_WX_APPID`、`TJ_WX_SECRET`。凭据缺失时接口返回配置错误。

| 微信错误码 | 排查 |
| --- | --- |
| 40013 / 40125 | 检查 AppID / AppSecret |
| 40029 / 40163 | code 无效或已使用，重新获取 |
| 45011 / -1 | 频率限制或微信繁忙，稍后重试 |

小程序 request 合法域名须配置 HTTPS 地址。双层 token 和业务转发见 [BFF 架构文档](../../../TJ_Project_Mp_Api/docs/architecture.md)。
