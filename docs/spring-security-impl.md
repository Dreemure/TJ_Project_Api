# Spring Security 实现层：现状与遗留项

> 定位：本文只记录**代码里实际怎么做的**——认证、授权、会话与令牌、限流、审计——以及遗留项和上线前动作。协议字段与端到端流程见 [authentication.md](authentication.md)；对象级/角色授权复审与已知缺口见 [security-audit.md](security-audit.md) §4；部署边界与密钥来源见 [security-hardening.md](security-hardening.md) §0、[ingress-tls.md](ingress-tls.md)。同一事实只在一处展开，其余用链接。
>
> 口径：2026-12-12，仓库 HEAD `50fa2cd`；§1–§2.3 的行号以该提交为准，工作区未提交改动见 §2.4。文中「未验证」表示只看过代码、没有实跑证据。
>
> 路径约定：证据列省略公共前缀——网关 `tj-gateway/src/main/java/com/tjxt/tjgateway/`（`Auth/`、`Config/`、`Filter/`）；auth `tj-auth/src/main/java/com/tjxt/tjauth/`（`Controller/`、`Filter/`、`Service/`、`Service/Impl/`、`Utils/`）；公共审计 `tj-common/src/main/java/com/tjxt/tjcommon/Security/`；SDK `tj-microservice-sdk/src/main/java/com/tjxt/tjmicroservice/`；trade/course 在各自模块的 `Utils/`，user 在 `Config/`。`JwtAuthenticationFilter` 在 auth 与 gateway 各有一份，网关那份写全路径。
>
> 并发提示：2026-12-12 23:31 起 `tj-auth`/`tj-user` 工作区出现未提交的认证改造（见 §2.4）。§1–§2.3 的行号与结论以 HEAD `50fa2cd` 为准，不随工作区漂移。

## 1. 现状表

### 1.1 认证

| 环节 | 当前做法 | 证据 |
| --- | --- | --- |
| 网关 access token 验签 | RS256；校验 issuer/audience/type；公钥按 `kid` 匹配，支持当前 + 上一把并行；本地 PEM 优先，否则拉 `/v2/jwks`（10 分钟定时、失败 30 秒节流重试、验签失败立即刷新一次） | `JwtTokenVerifier.java:78-107`；`JwksPublicKeyProvider.java:111-140,154-201,258-296`；`tj-gateway/src/main/resources/application.yaml:140-160` |
| 网关 DPoP | 全局 `WebFilter`；proof + jti 必填；校验 htm/htu/iat（300 秒）/ath；`jkt` 与 token `cnf.jkt` 双保险；Redis `SETNX` 防重放，TTL 取 token 剩余时间 | `DpopFilter.java:60-142`；`tj-gateway/src/main/java/com/tjxt/tjgateway/Filter/JwtAuthenticationFilter.java:95-101` |
| auth 登录 | 账号/密码/状态手工校验（`BCrypt.matches`），写 `login_record`，签发 access + refresh，refresh 放 HttpOnly Cookie | `AccountServiceImpl.java:70-105`（小程序登录 :141-164） |
| 下游用户上下文 | SDK 解 Base64 `user-info`，写入 `SecurityContext` 与 `UserContext`，`finally` 清理 | `UserContextFilter.java:40-75` |

### 1.2 授权

| 层 | 当前做法 | 证据 |
| --- | --- | --- |
| 网关路径级 | 权限表（20 秒刷新、3 秒超时、故障用旧快照）按 `roleId` 匹配；**没有规则** = 登录即可，**规则存在但角色集为空** = 拒绝；`sensitive-paths` 兜底，不满足写 `forbidden` 审计 | `PrivilegeAuthorizationManager.java:49-93`；`tj-gateway/src/main/resources/application.yaml:164-204`；[security-audit.md](security-audit.md) §4 |
| 服务方法级 | 64 处 `@PreAuthorize`，覆盖 10 个模块（auth 23、message 8、user 7、trade 6、course/promotion 各 4，media/data/exam/learning 各 3）；SDK 自动配置默认链 | 见 §2.2；`UserContextAutoConfiguration.java:71-108` |
| 对象级 | `OwnerGuard`（trade 订单归属）、`CourseAccessGuard`（课程/章节/课时，区分草稿/发布态）；learning、exam 为内联 `userId` 校验 | `OwnerGuard.java:28-42`；`CourseAccessGuard.java:63-157` |
| 例外 | pay-service 不依赖 SDK、无方法级安全；Boot 4 默认链会拦全部请求，已改为显式 `permitAll` 放行（2026-12-12 实测） | `tj-pay/pay-service/pom.xml:139-160`；`tj-pay/pay-service/src/main/java/com/tjxt/payservice/Config/PaySecurityConfig.java`；`tj-gateway/src/main/resources/application.yaml:171-204` |

### 1.3 会话与令牌

| 项 | 当前做法 | 证据 |
| --- | --- | --- |
| 有效期 | access 30 分钟；refresh 7 天（rememberMe 7 天只决定 Cookie `maxAge`）；refresh JTI 在 Redis TTL 7 天 | `JwtIssuer.java:131-215`；`tj-auth/src/main/resources/application.yaml` token 段 |
| 轮换 | 原子消费旧 JTI（`SETNX`）；会话按 userId 维护、`touch` 续期；改密撤销会话 | `JwtIssuer.java:314-322`；`WebSessionService.java:45-105` |
| 重放与宽限 | 复用已消费 JTI → 撤销**当前会话**（另一会话不受影响）；30 秒宽限期内重放返回同一对 token；超过 30 秒只拒绝、不撤销 | `JwtIssuer.java:330-348`；`AccountServiceImpl.java:237-258` |
| 管理端服务端会话 | 7 天固定过期（`touch` 不延长），每请求校验 `sessionId` 与撤销时间 | `WebSessionService.java:74-105`；`WebSessionVerifier.java:32-49` |

### 1.4 限流与审计

| 项 | 当前做法 | 证据 |
| --- | --- | --- |
| 登录限流/锁定 | 60 秒 30 次/IP（429 + `Retry-After`）；失败 5 次锁 300 秒 | `LoginRateLimitFilter.java:63-91`；`LoginAttemptGuard.java:36-66` |
| 刷新限流 | 60 秒 60 次/IP + 12 次/refresh Cookie | `RefreshRateLimitFilter.java:66-130` |
| 审计事件 | 8 类：`login_failed`、`login_locked`、`rate_limited`、`login_succeeded`、`refresh_rejected`、`refresh_reused`、`refresh_replay_grace`、`forbidden`；手机号掩码 | `SecurityAudit.java:21-94` |
| 审计字段 | `BaseEntity` 统一 `createBy/createTime/updateBy/updateTime/delFlag`，不是 Spring Data Auditing | [spring-annotations.md](spring-annotations.md) §4 |

## 2. 三档结论

### 2.1 已到位

| 项 | 证据 | 说明 |
| --- | --- | --- |
| 网关 JWT 验签与双钥并行 | `JwtTokenVerifier.java:78-107`；`JwksPublicKeyProvider.java:258-296` | 换钥期间新旧 token 都能过 |
| DPoP 全局强制 | `DpopFilter.java:60-142` | 在网关统一拒绝，业务无感 |
| 白名单枚举 | `ExcludePathMatcher.java:50-69`；`GatewaySecurityConfig.java:83-89` | 默认拒绝，白名单显式列出 |
| 路径级鉴权 + 敏感路径兜底 | `PrivilegeAuthorizationManager.java:70-93` | 权限表缺失时敏感路径仍要求角色 |
| refresh 轮换、重放撤销、宽限复用 | `JwtIssuer.java:314-348`；`AccountServiceImpl.java:237-258` | 重放会踢掉当前会话（另一会话仍有效） |
| 登录/刷新限流与失败锁定 | `LoginRateLimitFilter.java:63-91`；`LoginAttemptGuard.java:52-66` | Redis 异常时放行，属可用性取舍 |
| 对象级（现有覆盖） | `OwnerGuard.java`；`CourseAccessGuard.java` | 仅 trade/course 有专门 Guard |
| 自动化测试 | 见下方「本次验证」 | 36 个测试类、164 个用例全绿（另：pay-service 10 例，见 §2.3⑤） |

**本次验证**：在 23:30 的 HEAD 工作树上跑 `mvn -pl tj-common,tj-microservice-sdk,tj-gateway,tj-auth test`（Maven 3.9.16 / JDK 25）→ BUILD SUCCESS，exit code 0。测试类/用例：tj-common 11/61、tj-microservice-sdk 4/8、tj-gateway 11/55、tj-auth 10/40，合计 36/164，0 失败 0 错误。此后 `tj-auth`/`tj-user` 出现未提交改动，本结果不代表工作区最新代码；另外 `target/surefire-reports` 里有已删除 mTLS 用例的历史残留报告，统计时必须按 mtime 过滤。

### 2.2 基本到位

| 项 | 现状 | 缺口 |
| --- | --- | --- |
| 服务方法级 | 64 处注解、10 个模块有覆盖 | pay-service 0 处；gateway 不用 `@PreAuthorize`（自定义链） |
| 对象级 | trade/course 有 Guard，其余内联校验 | 无统一抽象，覆盖靠人 |
| 服务端会话 | 管理端有 7 天固定会话 | 门户仍为纯 JWT，无 sessionId |
| 审计 | 8 类事件与关键分支齐全 | 只进日志，无落库、无指标、无告警 |
| 密码 | `BCryptPasswordEncoder` 直用 | 无 `DelegatingPasswordEncoder`，无散列升级路径 |
| 权限模型 | `ROLE_*` + `roleId` 1–7 | 无权限码/资源-动作，表达能力有限 |

### 2.3 未到位

**① AuthenticationManager 迁移（进行中）**

HEAD `50fa2cd` 上仓库内 `grep -R "AuthenticationManager\|UserDetailsService\|DaoAuthenticationProvider"` 无命中；登录仍是 `AccountServiceImpl.login()` 手写校验（:70-105），返回 `LoginUserDTO`。工作区已有未提交的实现，见 §2.4。目标形态：自定义 `AuthenticationProvider`（gRPC 取用户，密码由 user 服务校验，本地 `PasswordEncoder` 仅作回退），认证事件交给 `AuthenticationEventPublisher`，`AccountServiceImpl` 只保留会话/令牌编排。→ P1。

**② 密码编码器兼容策略（DelegatingPasswordEncoder）**

HEAD 上 `UserConfig.java:20-21` 直接 `new BCryptPasswordEncoder()`；`db/schema.sql:2693-2727` 的散列全部是裸 `$2a$10$...`，没有 `{bcrypt}` 前缀。若直接把登录改为 `PasswordEncoderFactories.createDelegatingPasswordEncoder()`，未带前缀的存量散列会抛 `There is no PasswordEncoder mapped for the id "null"`。工作区已按「默认匹配 BCrypt + `{bcrypt}` 前缀」起草（§2.4），尚未提交。仍需补：登录成功后 rehash 回写（现只有 `upgradeEncoding` 判断，没有落库动作）。→ P1。

**③ AuthenticationEventPublisher 审计**

HEAD 上无 `AuthenticationEventPublisher`，审计靠 12 处手工调用 `SecurityAudit`：`AccountServiceImpl` 6 处（:101、:217、:232、:243、:249、:254）、`LoginAttemptGuard` 2 处（:42、:58）、`PrivilegeAuthorizationManager` 2 处（:81、:90）、两个限流过滤器各 1 处（`LoginRateLimitFilter:63`、`RefreshRateLimitFilter:70`）。工作区已加 `DefaultAuthenticationEventPublisher` + 监听器（§2.4），尚未提交，测试结果未见。接 publisher 后 Spring 只覆盖认证成功/失败，授权拒绝仍要手工；需保留 `login_locked`、`rate_limited`、`refresh_*` 这些框架不产的事件，并确认 gRPC 异常分支（不走认证事件）仍有审计。→ P1。

**④ 权限码模型（当前仅 ROLE_*）**

角色只有 `ROLE_*`（`RoleUtils.resolve`），网关按 `roleId` 集合匹配 `PrivilegeRule`，业务侧用 `hasRole('STAFF')` 一类表达式。没有「资源:动作」权限码，无法表达同角色在不同资源上的差异；`security-audit.md` §4 已记录该结构限制。→ P1。

**⑤ pay-service 安全链：已定性（2026-12-12 实测，改为显式放行）**

`tj-pay/pay-service/pom.xml:139-160` 引了 `spring-boot-starter-security`，但不依赖 tj-microservice-sdk；模块内无 `@PreAuthorize`、无 `UserContextFilter`。**实测结论：Boot 4.1.3（Spring Security 7.1.3）只有 starter、无自定义链时会拦截全部请求**——自动配置 `ServletWebSecurityAutoConfiguration` 注册的默认链是 `anyRequest().authenticated()` + `formLogin` + `httpBasic`（`SecurityFilterChainConfiguration#defaultSecurityFilterChain`，`@ConditionalOnDefaultServletWebSecurity`），匿名 `GET /v2/pay-channels/list` 返回 `401` 且带 `WWW-Authenticate: Basic realm="Realm", charset="UTF-8"`；同一路径带 `Accept: text/html` 时则由 formLogin 入口点 `302` 到 `/login`；同时 `UserDetailsServiceAutoConfiguration` 生成并打印 `Using generated security password: <uuid>`（`InMemoryUserDetailsManager`），即 pay-service 此前无法被网关正常调用。

修复：新增 `tj-pay/pay-service/src/main/java/com/tjxt/payservice/Config/PaySecurityConfig.java`，显式 `SecurityFilterChain`——`csrf`/`httpBasic`/`formLogin`/`logout` 关闭、`sessionManagement(STATELESS)`、`anyRequest().permitAll()`；注释写明理由：身份由网关 JWT 保证、服务仅 ClusterIP、回调按签名校验，服务内再拦无额外安全增益；若日后做用户级鉴权，须先解决 `user-info` 头的信任边界（服务网内可伪造），不能只引 SDK。这与 §3「入口单向 HTTPS、应用层身份由 DPoP + user-info 头承担」一致。

验证：`mvnw -pl :pay-service -am test` → pay-service 10 例全绿（4 个安全探针：`PayServiceDefaultSecurityChainTest` 断言匿名 API 401+Basic、浏览器请求 302 到 `/login`；`PaySecurityConfigTest` 断言放行后 200/405；另 6 例为既有用例），BUILD SUCCESS；探针日志见 2026-12-12 运行记录。

网关 `sensitive-paths` 仍只覆盖 `/v2/pay-channels` 的写操作，`/v2/orders` 等仅要求登录（范围与限制见 [security-audit.md](security-audit.md) §4）。`docker/nacos/pay-service.yaml:30-37` 配了 `tj.auth.exclude-path`，但 pay-service 没有代码读取该键，属无效配置。→ 已从 P0 降级；剩余是网关上写路径覆盖评估（§4 P1）。

**⑥ 审计日志未落库 / 无告警**

`SecurityAudit.java:12` 只有一个 `Logger`；仓库仅 `docker/canal`、`docker/canal-adapter` 两个 logback 配置，与业务审计无关。审计只随容器日志走，无独立表、无异步写入、无指标、无告警。→ 落库 P1，告警 P2。

### 2.4 已完成并提交（395d072，2026-12-12）

`tj-auth`/`tj-user` 的改动针对的正是 ①–③，**已实现、通过测试并提交**。

| 新增/改动 | 作用 |
| --- | --- |
| `tj-auth/src/main/java/com/tjxt/tjauth/Config/AuthenticationConfig.java`（新增） | 定义 `PasswordEncoder`（`LegacyPasswordEncoder`）、`DaoAuthenticationProvider`（`TjDaoAuthenticationProvider`）、`DefaultAuthenticationEventPublisher`、`ProviderManager` 形式的 `AuthenticationManager` |
| `tj-auth/src/main/java/com/tjxt/tjauth/Security/`（新增） | `LoginUserDetails`、`PhoneUserDetailsService`（按手机号/用户名走 gRPC 取用户，密码与验证码由 user 服务校验）、`LoginCredentialContext`（ThreadLocal 传表单，try-with-resources 清理）、`TjDaoAuthenticationProvider`（远程已校验且无散列时跳过本地匹配）、`AuthenticationEventListener`（成功/失败事件 → `SecurityAudit`）、`LegacyPasswordEncoder`（`{bcrypt}` 委托匹配，裸 bcrypt 回退） |
| `AccountServiceImpl.java`（修改） | 登录改为 `authenticationManager.authenticate()`，失败统一 `BadRequestException("登录信息有误")`；成功不再手工写 `loginSucceeded` |
| `LoginAttemptGuard.java`（修改） | 移除手工 `loginFailed`，失败审计交给事件监听器；`login_locked` 仍在此处 |
| `tj-user/src/main/java/com/tjxt/tjuser/Config/UserConfig.java`（修改） | `DelegatingPasswordEncoder` + `setDefaultPasswordEncoderForMatches(new BCryptPasswordEncoder())`，新密码写 `{bcrypt}` |

验证结果（2026-12-12 23:37，工作区）：`mvnw -pl tj-auth,tj-user,tj-gateway -am test` → common 61、sdk 8、auth 60（新增 20）、gateway 55、user 11（新增 6），BUILD SUCCESS。仍缺：登录成功后的 rehash 回写、gRPC 异常分支的失败审计。

> 2026-12-12 23:51 审计对齐补充：`AuthenticationConfig` 为 `InternalAuthenticationServiceException` 增加 `AuthenticationFailureServiceExceptionEvent` 映射。Spring Security 7 的 `DefaultAuthenticationEventPublisher` 按异常类型（含父类）查表，`InternalAuthenticationServiceException`（`DaoAuthenticationProvider` 包装 UserDetailsService/gRPC 异常的产物）及其父类默认无映射，失败事件会被静默丢弃；补映射后仍由 `AuthenticationEventListener` 唯一输出 `login_failed`，service 层不重复记账。新增 `AuthenticationAuditAlignmentTest` 7 例（成功、密码错、账号不存在、验证码成功/失败、gRPC 返回 null、gRPC 抛异常、锁定），`-pl tj-auth -am test` → auth 67，BUILD SUCCESS。

## 3. 运维边界

**入口 HTTPS：已开。** `k8s/apps/ingress.yaml:25-31` 为 portal/admin/api.localhost 三个 host 配了 `spec.tls`，证书 Secret `tj-public-tls`（`rules` 里另有 mp-api.localhost，未列入 `tls.hosts`）；kind 环境用自签证书手工创建，`k8s/deploy.ps1:111-112` 单独 apply ingress。`k8s/apps/kustomization.yaml` 里 `# - ingress.yaml` 仍是注释状态，入口资源不在 kustomize 清单内。注意 [ingress-tls.md](ingress-tls.md) 的 TLS 章节（HEAD L56 表格、L184 步骤）仍写「tls 整段被注释」、让读者「取消 spec.tls 的注释」，与 ingress.yaml 现状不符（见 P2；该文正在被他处修订，行号以 HEAD 为准）。

**mTLS：不做。** 决策见 [security-hardening.md](security-hardening.md) §0「当前部署边界」与 [ingress-tls.md](ingress-tls.md) §0.1：只做入口单向 HTTPS，ingress→网关、服务间均明文 HTTP（gRPC 明文），应用层身份由 DPoP + `user-info` 头承担。不是「待补」，是明确边界。

**JWT 双钥与 kid。** `kid` 由公钥 DER 的 SHA-256 前 16 字节派生（`JwtKeyId.java`，不是严格 RFC 7638 thumbprint）；`/v2/jwks` 同时发布当前公钥与 `previous-public-key-path` 指向的上一把（`JwkController.java:44-52`）。网关每 10 分钟拉 JWKS，失败 30 秒重试，验签失败立即刷新一次；auth 验旧 refresh 时按 previous key 回退（`JwtIssuer.java:288-306`）。

**密钥来源。** k8s Secret `gateway-signing-key` 以文件挂载到 `/run/secrets/gateway-private-key/private_key.pem`、`public_key.pem`（`k8s/apps/backend-services.yaml:75-78,114-121`）；本地/kind 由 `k8s/generate-security-secrets.ps1` 在 `docker/keys` 生成后 `kubectl create secret`（:77-106）。Nacos 里用 `TJ_JWT_PRIVATE_KEY` 等环境变量注入（值是 `file:` 路径），`allow-default-key=false`。没有 Vault/KMS，轮换靠改 Secret + 重启。

**轮换边界。** 支持「加新钥 → 旧钥留在 previous → 重启 auth」的半自动流程；没有定时轮换、没有回滚脚本。换钥后网关最多 10 分钟才拿到新 JWKS，期间新 token 验签失败会触发一次主动刷新，可缩短窗口。

## 4. 上线前 checklist

### P0（阻塞上线）

- [x] **pay-service 安全链定性**（2026-12-12 已实测）：Boot 4.1.3 默认链拦截全部请求（API 请求匿名 401 + `WWW-Authenticate: Basic realm="Realm"`，浏览器请求 302 到 `/login`，并生成随机密码 `Using generated security password: ...`）；已改为显式 `permitAll` 链并加探针测试（见 §2.3⑤）。剩余：网关 `sensitive-paths` 是否覆盖全部写路径。
- [ ] **生产密钥与证书复核**：确认 Secret 不是仓库默认密钥，`allow-default-key=false` 生效；门户/管理端/小程序域名的证书链有效（kind 自签不可用于线上）。
- [ ] **真实 Redis 联调**：refresh 重放撤销、30 秒宽限复用、失败 5 次/300 秒锁定、限流阈值，按 §1.3/§1.4 的数字逐项验一遍。

### P1（上线前尽量完成）

- [x] 完成并验证 AuthenticationManager/`DaoAuthenticationProvider` 迁移：**已提交 `395d072`**，auth 60 个测试（新增 20）覆盖成功/密码错/账号不存在/账号禁用/会话建立；gRPC 异常分支已由 `AuthenticationAuditAlignmentTest` 覆盖（见 §2.4 补充）。
- [x] 完成密码编码器兼容：**已提交 `395d072`**（`LegacyPasswordEncoder` + tj-user 的 `DelegatingPasswordEncoder`，见 §2.4）；仍缺登录成功 rehash 回写 `{bcrypt}`。
- [x] 完成 `AuthenticationEventPublisher` 审计对齐：`login_locked` 仅 `LoginAttemptGuard` 输出，`login_failed` 仅 `AuthenticationEventListener` 输出；`rate_limited`/`refresh_*` 仍由过滤器与服务手工记，无事件覆盖、无重复；gRPC 包装异常通过 `AuthenticationConfig` 的异常映射进入监听器（2026-12-12，`AuthenticationAuditAlignmentTest` 7 例）。
- [ ] 权限码模型：`ROLE_*` 之外补「资源:动作」，网关规则与 `@PreAuthorize` 同步迁移。
- [ ] 网关写路径覆盖：`sensitive-paths` 目前只收紧 `/pay/v2/pay-channels` 的 `POST/PUT`，需评估 `/v2/orders`、退款等写接口是否也应收紧到员工角色（当前仅要求登录）。
- [x] 审计落库：`login_failed`、`login_locked`、`rate_limited`、`login_succeeded`、`refresh_rejected`、`refresh_reused`、`refresh_replay_grace`、`forbidden` 已入 `security_audit_log`（2026-12-13：有界队列 + 批写 + Redis Stream 消费 + 分批清理 + 字段脱敏）。

### P2（可排期）

- [ ] 审计告警：失败登录突增、`refresh_reused`、`forbidden` 突增接入告警通道。
- [ ] 密钥轮换演练与自动化（双钥窗口、回滚步骤固化成脚本）。
- [x] 文档同步（2026-12-12）：已更新 [ingress-tls.md](ingress-tls.md) §1 现状表、[crypto-algorithms.md](crypto-algorithms.md) 的 kid 行、[authentication.md](authentication.md) §9 测试类清单；剩余按本清单继续收尾。
- [ ] 服务端会话覆盖门户（当前仅管理端）。
- [ ] `tj-media` 文件表 `user_id` 归属，见 [security-audit.md](security-audit.md) §4。
