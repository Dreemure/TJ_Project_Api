# Spring Security 实现层：现状与遗留项

> 定位：本文只记录**代码里实际怎么做的**——认证、授权、会话与令牌、限流、审计——以及遗留项和上线前动作。协议字段与端到端流程见 [authentication.md](authentication.md)；对象级/角色授权复审与已知缺口见 [security-audit.md](security-audit.md) §4；部署边界与密钥来源见 [security-hardening.md](security-hardening.md) §0、[ingress-tls.md](ingress-tls.md)。同一事实只在一处展开，其余用链接。
>
> 口径：2026-12-13，仓库 HEAD `272560a`；§1–§2.3 的行号以该提交为准。文中「未验证」表示只看过代码、没有实跑证据；标「部分完成」的项在 §4 写明剩余边界。
>
> 路径约定：证据列省略公共前缀——网关 `tj-gateway/src/main/java/com/tjxt/tjgateway/`（`Auth/`、`Config/`、`Filter/`）；auth `tj-auth/src/main/java/com/tjxt/tjauth/`（`Controller/`、`Filter/`、`Service/`、`Service/Impl/`、`Utils/`）；公共审计 `tj-common/src/main/java/com/tjxt/tjcommon/Security/`；SDK `tj-microservice-sdk/src/main/java/com/tjxt/tjmicroservice/`；trade/course 在各自模块的 `Utils/`，user 在 `Config/`。`JwtAuthenticationFilter` 在 auth 与 gateway 各有一份，网关那份写全路径。

## 1. 现状表

### 1.1 认证

| 环节 | 当前做法 | 证据 |
| --- | --- | --- |
| 网关 access token 验签 | RS256；校验 issuer/audience/type；公钥按 `kid` 匹配，支持当前 + 上一把并行；本地 PEM 优先，否则拉 `/v2/jwks`（10 分钟定时、失败 30 秒节流重试、验签失败立即刷新一次） | `JwtTokenVerifier.java:78-107`；`JwksPublicKeyProvider.java:111-140,154-201,258-296`；`tj-gateway/src/main/resources/application.yaml:140-160` |
| 网关 DPoP | 全局 `WebFilter`；proof + jti 必填；校验 htm/htu/iat（300 秒）/ath；`jkt` 与 token `cnf.jkt` 双保险；Redis `SETNX` 防重放，TTL 取 token 剩余时间 | `DpopFilter.java:60-142`；`tj-gateway/src/main/java/com/tjxt/tjgateway/Filter/JwtAuthenticationFilter.java:95-101` |
| auth 登录 | `AuthenticationManager`（`ProviderManager` + `DaoAuthenticationProvider`）→ `PhoneUserDetailsService` 走 gRPC 取用户，密码/验证码由 user 服务校验；成功后建 Web 会话、签发 access + refresh；`LegacyPasswordEncoder` 匹配 `{bcrypt}` 与裸 bcrypt，登录成功且散列为旧格式时由 tj-user 回写 `{bcrypt}` | `AuthenticationConfig.java`；`PhoneUserDetailsService.java`；`AccountServiceImpl.java:82-114,313-318`；`UserServiceImpl.java:180,191-206` |
| 下游用户上下文 | SDK 解 Base64 `user-info`，写入 `SecurityContext`（`ROLE_*` + `perm` 权限码 authority）与 `UserContext`，`finally` 清理 | `UserContextFilter.java:40-75`（authority :52-63） |

### 1.2 授权

| 层 | 当前做法 | 证据 |
| --- | --- | --- |
| 网关路径级 | 权限表（20 秒刷新、3 秒超时、故障用旧快照）按 `roleId` 匹配；**没有规则** = 登录即可，**规则存在但角色集为空** = 拒绝；`sensitive-paths` 兜底，不满足写 `forbidden` 审计 | `PrivilegeAuthorizationManager.java:49-93`；`tj-gateway/src/main/resources/application.yaml:164-211`；[security-audit.md](security-audit.md) §4 |
| 服务方法级 | 65 处 `@PreAuthorize`，覆盖 10 个模块（auth 24、message 8、user 7、trade 6、course/promotion 各 4，media/data/exam/learning 各 3）；48 处 `hasAuthority` 生效，13 处仍是 `hasRole`（STAFF 6：tj-course 分类 4、tj-user 重置密码/改状态 2；ADMIN 7：trade 6、auth 审计 1），4 处 `isAuthenticated`（菜单查询、媒资删除） | 见 §2.2；`UserContextAutoConfiguration.java:71-108` |
| 权限码 | `privilege.code`（`资源:动作`）按 `roleId` 查出，登录时写入 token `perm`；网关原样透传，SDK 注入 `SimpleGrantedAuthority`。共 12 个内部码：role/menu/privilege 的 view/manage 绑角色 1；`exam:manage`、`learning:manage`、`data:manage`、`message:manage`、`promotion:manage`、`user:view` 绑员工角色 1/4/5/6/7（教师 3 不授 `exam:manage`） | `PrivilegeMapper.selectCodesByRoleId`；`AccountServiceImpl.java:327-330`；`JwtIssuer.java:157`；`JwtTokenVerifier.java:189`；`UserContextFilter.java:52-63`；`db/schema.sql:255-266`、`:347-383` |
| 对象级 | `OwnerGuard`（trade 订单归属）、`CourseAccessGuard`（课程/章节/课时，区分草稿/发布态）；learning、exam 为内联 `userId` 校验 | `OwnerGuard.java:28-42`；`CourseAccessGuard.java:63-157` |
| 例外 | pay-service 不依赖 SDK、无方法级安全；Boot 4 默认链会拦全部请求，已改为显式 `permitAll` 放行（2026-12-12 实测） | `tj-pay/pay-service/pom.xml:139-160`；`tj-pay/pay-service/src/main/java/com/tjxt/payservice/Config/PaySecurityConfig.java`；`tj-gateway/src/main/resources/application.yaml:171-211` |

### 1.3 会话与令牌

| 项 | 当前做法 | 证据 |
| --- | --- | --- |
| 有效期 | access 30 分钟；refresh 7 天（rememberMe 7 天只决定 Cookie `maxAge`）；refresh JTI 在 Redis TTL 7 天 | `JwtIssuer.java:131-215`；`tj-auth/src/main/resources/application.yaml` token 段 |
| 轮换 | 原子消费旧 JTI（`SETNX`）；会话按 userId 维护、`touch` 续期；改密撤销会话 | `JwtIssuer.java:314-322`；`WebSessionService.java:45-105` |
| 重放与宽限 | 复用已消费 JTI → 撤销**当前会话**（另一会话不受影响）；30 秒宽限期内重放返回同一对 token；超过 30 秒只拒绝、不撤销 | `JwtIssuer.java:330-348`；`AccountServiceImpl.java:237-258` |
| Web 服务端会话 | 7 天固定过期（`touch` 不延长），每请求校验 `sessionId` 与撤销时间；管理端与门户 Web 登录都建会话（门户另有 `auth:portal:user-sessions:{userId}` 索引），小程序委托凭证不查会话 | `WebSessionService.java:74-105`；`WebSessionVerifier.java:32-49`；`AccountServiceImpl.java:313-318`；网关 `JwtAuthenticationFilter.java:72-74` |

### 1.4 限流与审计

| 项 | 当前做法 | 证据 |
| --- | --- | --- |
| 登录限流/锁定 | 60 秒 30 次/IP（429 + `Retry-After`）；失败 5 次锁 300 秒 | `LoginRateLimitFilter.java:63-91`；`LoginAttemptGuard.java:36-66` |
| 刷新限流 | 60 秒 60 次/IP + 12 次/refresh Cookie | `RefreshRateLimitFilter.java:66-130` |
| 审计事件 | 8 类：`login_failed`、`login_locked`、`rate_limited`、`login_succeeded`、`refresh_rejected`、`refresh_reused`、`refresh_replay_grace`、`forbidden`；手机号掩码；事件经 `SecurityAudit` 总线进有界队列、网关事件经 Redis Stream 汇入，落 `security_audit_log` 并暴露指标 | `SecurityAudit.java:21-94`；`SecurityAuditLogWriter.java`；`SecurityAuditRedisConsumer.java` |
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
| AuthenticationManager 登录链 | `AuthenticationConfig.java`；`AccountServiceImpl.java:82-114` | 认证事件经 `AuthenticationEventPublisher` 输出审计 |
| 登录/刷新限流与失败锁定 | `LoginRateLimitFilter.java:63-91`；`LoginAttemptGuard.java:52-66` | Redis 异常时放行，属可用性取舍 |
| 对象级（现有覆盖） | `OwnerGuard.java`；`CourseAccessGuard.java` | 仅 trade/course 有专门 Guard |
| 审计落库 | `SecurityAuditLogWriter.java`；`SecurityAuditRedisConsumer.java`；`SecurityAuditLogCleaner.java` | 有界队列/批写/Stream 消费/30 天清理/字段脱敏 |
| 自动化测试 | 见下方「本次验证」 | 36 个测试类、164 个用例全绿（2026-12-12 23:30 基线；另 pay-service 10 例，见 §2.3⑤） |

**本次验证**：在 2026-12-12 23:30 的 HEAD 工作树上跑 `mvn -pl tj-common,tj-microservice-sdk,tj-gateway,tj-auth test`（Maven 3.9.16 / JDK 25）→ BUILD SUCCESS，exit code 0。测试类/用例：tj-common 11/61、tj-microservice-sdk 4/8、tj-gateway 11/55、tj-auth 10/40，合计 36/164，0 失败 0 错误。此后又有 23:37 的认证改造与 23:51 的审计对齐（auth 67），以及 2026-12-13 的权限码/审计落库/门户会话改动，**均未整体重跑**；本结果不代表当前工作区。另外 `target/surefire-reports` 里有已删除 mTLS 用例的历史残留报告，统计时必须按 mtime 过滤。

### 2.2 基本到位

| 项 | 现状 | 缺口 |
| --- | --- | --- |
| 服务方法级 | 65 处注解、10 个模块有覆盖；48 处 `hasAuthority`、13 处仍是 `ROLE_*` | pay-service 0 处；gateway 不用 `@PreAuthorize`（自定义链）；权限码覆盖 auth 三控制器与 user/message/promotion/learning/exam/data 管理端 |
| 对象级 | trade/course 有 Guard，其余内联校验 | 无统一抽象，覆盖靠人 |
| 服务端会话 | 管理端与门户 Web 登录都有 7 天固定会话 | 小程序委托凭证仍无服务端会话 |
| 审计 | 8 类事件齐全，已落库 + 指标 + 30 天清理 | 无外部告警通道（告警规则本轮在补） |
| 密码 | `DelegatingPasswordEncoder`（tj-user）+ `LegacyPasswordEncoder`（auth）；登录成功 rehash 回写 | 存量裸 bcrypt 只在登录时逐个升级，无批量迁移 |
| 权限模型 | `ROLE_*` + `roleId` 规则；`perm` 权限码已在 9 个模块的管理端生效 | 仍用 `ROLE_*` 的 13 处：trade 6（ADMIN）、tj-course 分类 4、tj-user 重置密码/改状态 2、auth 审计查询 1（ADMIN）；网关路径规则仍按 `roleId`；权限码不含资源实例 |

### 2.3 未到位

**① AuthenticationManager 迁移（已完成，`395d072`）**

`AccountServiceImpl.login()` 已改为 `authenticationManager.authenticate()`：`DaoAuthenticationProvider` 通过 `PhoneUserDetailsService` 走 gRPC 取用户，密码/验证码由 user 服务校验；失败统一 `BadRequestException("登录信息有误")`，成功不再手工写 `loginSucceeded`。`LoginAttemptGuard` 只保留锁定判断与 `login_locked`。→ 已关闭。

**② 密码编码器兼容（已完成，`395d072` + `1473c86`）**

auth 的 `LegacyPasswordEncoder` 先按 `{bcrypt}` 委托、裸 bcrypt 回退；tj-user 用 `DelegatingPasswordEncoder`（默认匹配 BCrypt，新密码写 `{bcrypt}`）。登录成功且库中散列没有 `{` 前缀时，`UserServiceImpl.upgradeLegacyPassword()` 用本次明文重新编码并回写，失败只打 WARN，不影响登录（`UserServiceImpl.java:180,191-206`）。存量裸散列仍是登录时逐个升级，没有批量迁移脚本。→ 已关闭。

**③ AuthenticationEventPublisher 审计（已完成，`395d072` + 2026-12-12 23:51 补充）**

`AuthenticationConfig` 注册 `DefaultAuthenticationEventPublisher`，`AuthenticationEventListener` 把成功/失败事件转成 `SecurityAudit`；`InternalAuthenticationServiceException` 已补异常映射，gRPC 返回 null / 抛异常 / 账号不存在 / 密码错 / 验证码错均有 `login_failed`。框架不产的 `login_locked`、`rate_limited`、`refresh_*` 仍由 `LoginAttemptGuard`、两个限流过滤器和 `AccountServiceImpl` 手工记，未发现重复。→ 已关闭。

**④ 权限码模型（部分完成：9 个模块的管理端已生效，trade/course 及少数 user 接口仍未迁移）**

`privilege` 表已补 `code` 列，现共 12 个内部码：`role:view`、`role:manage`、`privilege:view`、`privilege:manage`、`menu:view`、`menu:manage` 绑角色 1（admin）；`exam:manage`、`learning:manage`、`data:manage`、`message:manage`、`promotion:manage`、`user:view` 绑员工角色 1/4/5/6/7（超级管理员/系统管理员/财务专员/课程管理员/客服专员，教师 3 不授 `exam:manage`），保持原 `hasRole('STAFF')` 的放行范围（`db/schema.sql:255-266`，`role_privilege` 41-77）。登录时 `AccountServiceImpl.issueTokenPair()` 按 `roleId` 调 `PrivilegeMapper.selectCodesByRoleId()`，把码写入 token 的 `perm` 声明；网关验签后原样透传，SDK `UserContextFilter` 注入 `SimpleGrantedAuthority`。当前 48 处 `hasAuthority` 生效：tj-auth 22（Role/Privilege/Menu 三控制器）、tj-user 5、tj-message 8、tj-promotion 4、tj-learning/exam/data 各 3；`SecurityAuditLogController` 仍是 `hasRole('ADMIN')`。

剩余边界：13 处仍是 `ROLE_*`——trade 6（ADMIN，改 `trade:manage` 须先给财务 5 授码，否则属扩权，等业务确认）、tj-course 分类 4（STAFF）、tj-user 重置密码/改状态 2（STAFF）、auth 审计查询 1（ADMIN）；网关路径规则仍按 `roleId` 匹配，未改成按 `perm`；权限码粒度到“资源:动作”，不含单条资源实例；`perm` 是登录时快照，角色-权限变更后已签发 token 最多 30 分钟内仍带旧码，需重新登录立即生效。→ P1 部分完成。

**⑤ pay-service 安全链：已定性（2026-12-12 实测，改为显式放行）**

`tj-pay/pay-service/pom.xml:139-160` 引了 `spring-boot-starter-security`，但不依赖 tj-microservice-sdk；模块内无 `@PreAuthorize`、无 `UserContextFilter`。**实测结论：Boot 4.1.3（Spring Security 7.1.3）只有 starter、无自定义链时会拦截全部请求**——自动配置 `ServletWebSecurityAutoConfiguration` 注册的默认链是 `anyRequest().authenticated()` + `formLogin` + `httpBasic`（`SecurityFilterChainConfiguration#defaultSecurityFilterChain`，`@ConditionalOnDefaultServletWebSecurity`），匿名 `GET /v2/pay-channels/list` 返回 `401` 且带 `WWW-Authenticate: Basic realm="Realm", charset="UTF-8"`；同一路径带 `Accept: text/html` 时则由 formLogin 入口点 `302` 到 `/login`；同时 `UserDetailsServiceAutoConfiguration` 生成并打印 `Using generated security password: <uuid>`（`InMemoryUserDetailsManager`），即 pay-service 此前无法被网关正常调用。

修复：新增 `tj-pay/pay-service/src/main/java/com/tjxt/payservice/Config/PaySecurityConfig.java`，显式 `SecurityFilterChain`——`csrf`/`httpBasic`/`formLogin`/`logout` 关闭、`sessionManagement(STATELESS)`、`anyRequest().permitAll()`；注释写明理由：身份由网关 JWT 保证、服务仅 ClusterIP、回调按签名校验，服务内再拦无额外安全增益；若日后做用户级鉴权，须先解决 `user-info` 头的信任边界（服务网内可伪造），不能只引 SDK。这与 §3「入口单向 HTTPS、应用层身份由 DPoP + user-info 头承担」一致。

验证：`mvnw -pl :pay-service -am test` → pay-service 10 例全绿（4 个安全探针：`PayServiceDefaultSecurityChainTest` 断言匿名 API 401+Basic、浏览器请求 302 到 `/login`；`PaySecurityConfigTest` 断言放行后 200/405；另 6 例为既有用例），BUILD SUCCESS；探针日志见 2026-12-12 运行记录。

网关 `sensitive-paths` 目前已收紧 `/v2/pay-channels` 的 `POST/PUT`，以及 trade 的订单详情 `GET` 与退款审批 `PUT`；`/v2/orders` 下单/取消、`/v2/refund-apply` 申请等写接口仍仅要求登录，但 trade 用户侧已按 `userId` 做归属校验（退款申请校验明细归属、取消按 `userId` 过滤、订单取消/删除走 `OwnerGuard.requireOwner`），故保持「登录 + 归属」而不收窄到员工（范围与限制见 [security-audit.md](security-audit.md) §4）。`docker/nacos/pay-service.yaml:30-37` 配了 `tj.auth.exclude-path`，但 pay-service 没有代码读取该键，属无效配置。→ P0 已关闭；剩余是网关上写路径覆盖评估（§4 P1）。

**⑥ 审计日志未落库 / 无告警（落库已完成，告警部分完成）**

落库链路（`7a53de1`）：auth 进程内 `SecurityAuditLogWriter` 用容量 2000 的有界队列、批 200 / 2 秒刷盘，队列满丢事件并计 `security.audit.events.dropped`，写库失败计 `security.audit.persist.failures`；网关无数据源，事件经 Redis Stream `audit:events`（消费者组 `audit-writers`）由 auth 消费落库；`SecurityAuditSanitizer` 写库前脱敏；`SecurityAuditLogCleaner` 每天 03:30 清理 30 天前数据（批 1000、最多 100 批）；`SecurityAuditMetrics` 暴露 `security.audit.events`（按事件类型）。查询 `GET /v2/audit-logs`（网关 `/auth/v2/audit-logs`，`hasRole('ADMIN')`）。

告警：截至本口径（HEAD `272560a`）尚无告警规则与外部通道；P2 正在补 `login_failed` 突增（默认 300 秒窗口 10 次、冷却 60 秒）、`refresh_reused`、`forbidden`，相关实现仍在工作区（未提交，不纳入本节结论），也未做告警演练。→ 落库 P1 已关闭，告警 P2 部分完成。

### 2.4 已完成并提交（395d072，2026-12-12）

`tj-auth`/`tj-user` 的改动针对的正是 ①–③，**已实现、通过测试并提交**。

| 新增/改动 | 作用 |
| --- | --- |
| `tj-auth/src/main/java/com/tjxt/tjauth/Config/AuthenticationConfig.java`（新增） | 定义 `PasswordEncoder`（`LegacyPasswordEncoder`）、`DaoAuthenticationProvider`（`TjDaoAuthenticationProvider`）、`DefaultAuthenticationEventPublisher`、`ProviderManager` 形式的 `AuthenticationManager` |
| `tj-auth/src/main/java/com/tjxt/tjauth/Security/`（新增） | `LoginUserDetails`、`PhoneUserDetailsService`（按手机号/用户名走 gRPC 取用户，密码与验证码由 user 服务校验）、`LoginCredentialContext`（ThreadLocal 传表单，try-with-resources 清理）、`TjDaoAuthenticationProvider`（远程已校验且无散列时跳过本地匹配）、`AuthenticationEventListener`（成功/失败事件 → `SecurityAudit`）、`LegacyPasswordEncoder`（`{bcrypt}` 委托匹配，裸 bcrypt 回退） |
| `AccountServiceImpl.java`（修改） | 登录改为 `authenticationManager.authenticate()`，失败统一 `BadRequestException("登录信息有误")`；成功不再手工写 `loginSucceeded` |
| `LoginAttemptGuard.java`（修改） | 移除手工 `loginFailed`，失败审计交给事件监听器；`login_locked` 仍在此处 |
| `tj-user/src/main/java/com/tjxt/tjuser/Config/UserConfig.java`（修改） | `DelegatingPasswordEncoder` + `setDefaultPasswordEncoderForMatches(new BCryptPasswordEncoder())`，新密码写 `{bcrypt}` |

验证结果（2026-12-12 23:37，工作区）：`mvnw -pl tj-auth,tj-user,tj-gateway -am test` → common 61、sdk 8、auth 60（新增 20）、gateway 55、user 11（新增 6），BUILD SUCCESS。

> 2026-12-12 23:51 审计对齐补充：`AuthenticationConfig` 为 `InternalAuthenticationServiceException` 增加 `AuthenticationFailureServiceExceptionEvent` 映射。Spring Security 7 的 `DefaultAuthenticationEventPublisher` 按异常类型（含父类）查表，`InternalAuthenticationServiceException`（`DaoAuthenticationProvider` 包装 UserDetailsService/gRPC 异常的产物）及其父类默认无映射，失败事件会被静默丢弃；补映射后仍由 `AuthenticationEventListener` 唯一输出 `login_failed`，service 层不重复记账。新增 `AuthenticationAuditAlignmentTest` 7 例（成功、密码错、账号不存在、验证码成功/失败、gRPC 返回 null、gRPC 抛异常、锁定），`-pl tj-auth -am test` → auth 67，BUILD SUCCESS。

> 2026-12-13 后续提交：`335546a` 把 `privilege.code` 接入令牌（`perm` 声明 + SDK authority）；`20a9836` 把 tj-auth 的 Role/Privilege/Menu 三个控制器切到 `hasAuthority`，并补 6 个内部权限码种子；`7a53de1` 完成审计落库、门户会话管理、tj-media 归属与密钥轮换脚本。`1473c86` 补登录成功 rehash。

## 3. 运维边界

**入口 HTTPS：已开。** `k8s/apps/ingress.yaml:25-31` 为 portal/admin/api.localhost 三个 host 配了 `spec.tls`，证书 Secret `tj-public-tls`（`rules` 里另有 mp-api.localhost，未列入 `tls.hosts`）；kind 环境用自签证书手工创建，`k8s/deploy.ps1:111-112` 单独 apply ingress。`k8s/apps/kustomization.yaml` 里 `# - ingress.yaml` 仍是注释状态，入口资源不在 kustomize 清单内。注意 [ingress-tls.md](ingress-tls.md) 的 TLS 章节（HEAD L56 表格、L184 步骤）仍写「tls 整段被注释」、让读者「取消 spec.tls 的注释」，与 ingress.yaml 现状不符（见 P2；该文正在被他处修订，行号以 HEAD 为准）。

**mTLS：不做。** 决策见 [security-hardening.md](security-hardening.md) §0「当前部署边界」与 [ingress-tls.md](ingress-tls.md) §0.1：只做入口单向 HTTPS，ingress→网关、服务间均明文 HTTP（gRPC 明文），应用层身份由 DPoP + `user-info` 头承担。不是「待补」，是明确边界。

**JWT 双钥与 kid。** `kid` 由公钥 DER 的 SHA-256 前 16 字节派生（`JwtKeyId.java`，不是严格 RFC 7638 thumbprint）；`/v2/jwks` 同时发布当前公钥与 `previous-public-key-path` 指向的上一把（`JwkController.java:44-52`）。网关每 10 分钟拉 JWKS，失败 30 秒重试，验签失败立即刷新一次；auth 验旧 refresh 时按 previous key 回退（`JwtIssuer.java:288-306`）。

**密钥来源。** k8s Secret `gateway-signing-key` 以文件挂载到 `/run/secrets/gateway-private-key/private_key.pem`、`public_key.pem`（`k8s/apps/backend-services.yaml:75-78,114-121`）；本地/kind 由 `k8s/generate-security-secrets.ps1` 在 `docker/keys` 生成后 `kubectl create secret`（:77-106）。Nacos 里用 `TJ_JWT_PRIVATE_KEY` 等环境变量注入（值是 `file:` 路径），`allow-default-key=false`。没有 Vault/KMS，轮换靠改 Secret + 重启。

**轮换边界。** `scripts/rotate-jwt-keys.ps1` 支持生成新钥（`-DryRun` 预演、`-Force`）并保留上一把公钥；[key-rotation.md](key-rotation.md) 固化了手工演练、回滚和「不自动改 Secret」的边界。没有定时轮换、没有接 Vault/KMS，也还没有真实换钥演练（§4 P2）。换钥后网关最多 10 分钟才拿到新 JWKS，期间新 token 验签失败会触发一次主动刷新，可缩短窗口。

## 4. 上线前 checklist

### P0（阻塞上线）

- [x] **pay-service 安全链定性**（2026-12-12 已实测）：Boot 4.1.3 默认链拦截全部请求（API 请求匿名 401 + `WWW-Authenticate: Basic realm="Realm"`，浏览器请求 302 到 `/login`，并生成随机密码 `Using generated security password: ...`）；已改为显式 `permitAll` 链并加探针测试（见 §2.3⑤）。网关写路径的剩余边界转入 P1。
- [ ] **生产密钥与证书复核**（2026-12-13 完成配置复核）：Secret 由 `k8s/generate-security-secrets.ps1` 从 `docker/keys`（已 gitignore）生成，仓库里只有 tj-auth 的开发兜底 PEM，`allow-default-key=false` 生效；门户/管理端入口的证书链需上线时用真实域名验证，本地无法验证线上链，标记**待上线验证**（小程序入口同理）。
- [x] **真实 Redis 联调**（2026-12-12 完成）：在 kind 的真实 Redis（`tj-redis`，非 mock）按 §1.3/§1.4 验过 8 项：refresh 正常轮换、旧 refresh 重放撤销当前会话、30 秒宽限复用、超宽限拒绝但不撤销、连续 5 次密码错锁 5 分钟、登录/刷新限流均返回 429；明细见 [security-audit.md](security-audit.md) §1。

### P1（上线前尽量完成）

- [x] 完成并验证 AuthenticationManager/`DaoAuthenticationProvider` 迁移：**已提交 `395d072`**，auth 60 个测试（新增 20）覆盖成功/密码错/账号不存在/账号禁用/会话建立；gRPC 异常分支已由 `AuthenticationAuditAlignmentTest` 覆盖（见 §2.4 补充）。
- [x] 完成密码编码器兼容：**已提交 `395d072`**（`LegacyPasswordEncoder` + tj-user 的 `DelegatingPasswordEncoder`，见 §2.4）；登录成功 rehash 由 `1473c86` 补齐（`UserServiceImpl.java:180,191-206`，旧散列无 `{` 前缀时回写，失败只 WARN）。
- [x] 完成 `AuthenticationEventPublisher` 审计对齐：`login_locked` 仅 `LoginAttemptGuard` 输出，`login_failed` 仅 `AuthenticationEventListener` 输出；`rate_limited`/`refresh_*` 已由过滤器/服务调用 `SecurityAudit` 进入事件总线（监听器侧覆盖 rate_limited / refresh_rejected 突增告警）；gRPC 包装异常通过 `AuthenticationConfig` 的异常映射进入监听器（2026-12-12，`AuthenticationAuditAlignmentTest` 7 例）。
- [x] **权限码模型（部分完成）**：已完成 `privilege.code`、12 个内部码（auth 三资源 6 个绑角色 1；exam/learning/data/message/promotion/manage 与 user:view 绑员工角色 1/4/5/6/7）、登录写 `perm`、SDK 注入 authority、9 个模块 48 处 `hasAuthority` 生效。剩余边界：13 处仍是 `ROLE_*`——trade 6（ADMIN）、auth 审计 1（ADMIN）、tj-course 分类 4、tj-user 重置密码/改状态 2（STAFF）；网关路径规则仍按 `roleId`；权限码不含资源实例；角色-权限变更后需重新登录才更新 token 快照。
- [x] **网关写路径覆盖（部分完成）**：管理侧已收紧 `GET /trade/v2/order-details`、`PUT /trade/v2/refund-apply/approval`（`af0d8ed`）和 `/pay/v2/pay-channels` 的 `POST/PUT`（仓库 `tj-gateway/src/main/resources/application.yaml:171-211`）。用户侧 `/v2/orders`、`/v2/refund-apply` 不按角色收窄：trade 已按 `userId` 做归属校验（退款申请校验明细归属、取消按 `userId` 过滤、订单取消/删除走 `OwnerGuard.requireOwner`），收紧到员工会挡住学员/教师。管理写接口已收紧（message/promotion/data/exam/learning 写 + pay-channels + media DELETE + auth 管理端，两份 yaml 各 33 条，`GatewaySensitivePathParityTest` 钉住一致）。剩余口径差异：`UserController` 的 reset-password / updateUserStatus 仍用 `hasRole('STAFF')`，与网关 `[1,4,5,6,7]` 等价但未换码；pay-service 本身无方法级安全，写接口仍靠登录。
- [x] 审计落库：`login_failed`、`login_locked`、`rate_limited`、`login_succeeded`、`refresh_rejected`、`refresh_reused`、`refresh_replay_grace`、`forbidden` 已入 `security_audit_log`（2026-12-13：有界队列 + 批写 + Redis Stream 消费 + 30 天清理 + 字段脱敏 + 指标）。

### P2（可排期）

- [x] **审计告警（部分完成）**：已提交 `1adbd69`——`login_failed` 突增（默认 300 秒窗口 10 次、冷却 60 秒）、`refresh_reused`、`forbidden` 的结构化 WARN + `security.audit.alerts` 指标（`tj-common/Security/AuditAlertListener`，6 个单测）。告警规则覆盖 login_failed/forbidden/rate_limited/refresh_rejected 突增与 refresh_reused。剩余：未接外部通道（钉钉/企微/邮件/Prometheus Alertmanager），未做告警演练；网关 `forbidden` 只经 Redis Stream 落库，尚未中继进本地总线，告警监听器暂收不到网关侧事件。
- [x] **密钥轮换演练与自动化（部分完成）**：`scripts/rotate-jwt-keys.ps1`（`-DryRun`/`-Force`）与 [key-rotation.md](key-rotation.md) 已固化手工演练与回滚步骤；2026-12-13 已在本地临时目录按 `key-rotation.md` §8 完成脚本演练（PS5.1/7.7.1/OpenSSL 3.5.4/Java 25 验签），未连集群。剩余：集群侧真实换钥演练未做，未接 Vault/KMS/External Secrets，无定时轮换与自动回滚。
- [x] 文档同步（2026-12-13）：本轮更新本清单、§1–§3 与 [authentication.md](authentication.md) §4.2/§6/§10；对应提交 `335546a`、`20a9836`、`7a53de1`、`1473c86`。
- [x] 服务端会话覆盖门户：`7a53de1` 已完成——门户 Web 登录建会话并可按设备撤销；小程序委托凭证仍是无状态短期 token（网关不查会话，见 §1.3）。
- [x] `tj-media` 文件表 `user_id` 归属：`7a53de1` 已完成——`file`/`media` 加 `user_id`，`FileAccessGuard` 校验归属（STAFF 放行，非 STAFF 只能删自己的，NULL 仅 STAFF 可删）；`db/migrations` 没有对应迁移脚本，既有库需手工 `ALTER TABLE`（见 [security-audit.md](security-audit.md) §4）。
