# 安全基线审计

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
  需要时自己按 [`configuration.md`](configuration.md) 配，不在本次审计结论里。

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
| tj-media | `DELETE /v2/files/{id}`、`/v2/medias/{mediaId}`、`/v2/medias` | 原无授权；已收紧为 `hasRole('STAFF')` |
| tj-course | 课程管理端：基础信息、章节、题目、教师、上下架、删除 | 新增 `CourseAccessGuard`：员工可管理全部；教师仅限自己的课程（草稿创建人 / 草稿关联教师 / 已发布关联教师）。`see=1` 的查看接口不受限 |
| tj-message | 短信模板、通知任务、通知模板、短信平台管理写接口 | 原为登录即可访问；已收紧为 `hasRole('STAFF')` |
| tj-pay | 支付渠道 `POST/PUT /v2/pay-channels` | pay-service 无 SDK/方法级安全，由网关 `sensitive-paths` 收紧为员工；服务内已显式 `permitAll`（Boot 4.1 默认链会拦全部请求，2026-12-12 实测匿名 401 + `WWW-Authenticate: Basic`，见 [spring-security-impl.md](spring-security-impl.md) §2.3⑤）；回调与下单接口不动 |

> **tj-media 的已知限制**：`file` 表没有上传者字段，删除无法按归属校验，只能按角色收紧。若以后要支持"学员删除自己上传的头像"，需要给 `file` 表补 `user_id`（含迁移）再补归属校验。
>
> **tj-course 的已知限制**：课程列表（`/v2/courses/page`）返回全部课程的元数据，没有按教师过滤；教师不能编辑别人的课程，但能看到列表。若要把列表也收成"教师只看自己的"，需要在查询里按草稿/正式教师关联过滤。
>
> **tj-course 未动的部分**：课程评价等接口不在本次范围（分类管理已补 `hasRole('STAFF')`）。
>
> **空角色规则（2026-12 收紧）**：权限表里"配了路径但没分配任何角色"的规则，网关不再按"登录即可访问"处理，而是一律拒绝（`PrivilegeRule.allows`）；`db/schema.sql` 的 `role_privilege` 种子同时清理了 4 条指向已不存在 privilege 的历史残留。

tj-user 与 tj-media 增加了"注解护栏"测试（反射断言 `@PreAuthorize`），并为 `/v2/users/list` 增加了脱敏投影测试，防止后续重构把授权或脱敏逻辑丢掉。
