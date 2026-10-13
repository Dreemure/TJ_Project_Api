# 小程序登录（Java 侧实现，**保留作学习参考**）

> ⚠️ **先读这段**：这份文档描述的是 **Java 侧（`tj-auth`）**的小程序登录实现。
> 小程序**实际上不用它** —— 小程序有自己的独立后端 `TJ_Project_Mp_Server`（Elysia + Node.js），
> 登录也由那边完成。
>
> 那为什么还留着这份实现？因为项目负责人明确要求**保留它作学习参考**：
> 它演示了"在一个 Spring Cloud 微服务体系里接微信登录"该怎么做。
> 删除它之前请先确认没有人在参考它。
>
> 两边的关系与取舍见 `docs/architecture.md`（Api 侧）与
> `TJ_Project_Mp/docs/miniprogram-security.md`（小程序侧）。

## 一、接口

```
POST /auth/v2/accounts/wx/login     ← 经网关（StripPrefix=1 后到 auth 服务是 /v2/accounts/wx/login）
```

请求体（`WxLoginFormDTO`）：

| 字段 | 必填 | 说明 |
|:--|:--:|:--|
| `type` | 是 | 登录方式：**3 = 小程序 code 登录**，**4 = 手机号一键登录** |
| `code` | 条件 | `type=3` 时必填。`uni.login()` 拿到的**一次性** code |
| `phoneCode` | 条件 | `type=4` 时必填。`<button open-type="getPhoneNumber">` 回调里的 code |
| `rememberMe` | 否 | 是否延长会话 |

响应：与其他登录接口一致，返回 access token（refresh token 走 HttpOnly Cookie）。

网关白名单已包含 `/auth/v2/accounts/wx/login`（`tj.auth.exclude-path`），
否则"换取 token 这一步"本身就会被拦。

## 二、两条链路的实现状态

### 2.1 手机号一键登录（`type=4`）—— **链路可用，但差最后一步**

```
小程序 getPhoneNumber → phoneCode
  → WxMiniappClient.exchangePhone(phoneCode)   ← ⚠️ 这里目前抛"尚未接入"
  → 用解密出的手机号查账号（不自动注册）
  → 签发 token
```

**为什么选"不自动注册"**：手机号一键登录拿到的是一个**未经本项目验证**的手机号。
若自动建号，等于绕过了注册时的验证码、昵称、密码策略。所以设计是
"该手机号已注册则登录，未注册则明确提示先去注册"。

**缺的那一步**：`exchangePhone` 需要**先获取并缓存微信的 `access_token`**
（`getuserphonenumber` 接口要求它），而 `WxMiniappClient` 目前没有做
access_token 的获取与缓存。当前实现直接抛出：

```
手机号解密尚未接入：需要先实现 access_token 获取与缓存
```

这是**刻意的**——宁可给一句明确的"尚未接入"，也不返回一个假 token。

### 2.2 小程序 code 登录（`type=3`）—— **换 openid 可用，但签不出 token**

```
小程序 uni.login() → code
  → WxMiniappClient.exchangeCode(code)      ← ✅ 已实现，调 code2session
  → 得到 openid / session_key
  → 按 openid 查用户                          ← ❌ 做不了：user 表没有 wx_openid 字段
  → 签发 token
```

`exchangeCode` 已经能正确换回 `openid`（含微信用 HTTP 200 + `errcode` 表达失败的解析）。
**但走到"按 openid 找用户"就断了**：`tj_user.user` 表**没有 `wx_openid` 列**，
既查不到、也没法绑定。

所以 `loginByWxCode` 目前**故意抛错**并在消息里带上缩写后的 openid
（`abbreviate()`，只留头尾几位，避免把 openid 打进日志）——
这样运维能看到"微信那边确实换回了 openid"，而不是以为凭据配错了。

要真正打通，需要：
1. 给 `tj_user.user` 加 `wx_openid`（可选再加 `wx_unionid`）列，并加唯一索引；
2. 提供"微信登录后绑定到已有账号"的入口（不能凭 openid 直接建号 —— 同上，会绕过注册策略）；
3. 处理 unionid：同一用户在不同小程序/公众号下 openid 不同，跨端识别要靠 unionid。

## 三、怎么启用

配置（环境变量或 Nacos）：

```yaml
tj:
  wx:
    miniapp:
      appid: ${TJ_WX_APPID:}
      secret: ${TJ_WX_SECRET:}
      code2-session-url: https://api.weixin.qq.com/sns/jscode2session
```

`WxMiniappProperties.isConfigured()` 会在凭据缺失时返回 false，
接口随即返回**说明缺哪个环境变量**的错误，而不是 500 堆栈。

> 小程序端还需在微信公众平台把后端域名加入 **request 合法域名**（必须 HTTPS 且已备案）。
> 本地调试可在开发者工具里勾"不校验合法域名"。

## 四、错误码

`WxMiniappClient.describeError()` 把微信的 `errcode` 翻译成可读提示，避免把
`40013` 这类数字直接丢给用户：

| errcode | 含义 | 提示 |
|:--|:--|:--|
| `40013` | appid 无效 | 检查 AppID 配置 |
| `40125` | secret 无效 | 检查 AppSecret 配置 |
| `40029` | code 无效 | code 是一次性的，重复使用会失败 |
| `40163` | code 已被使用 | 同上：**每次登录都要重新 `uni.login()`**，不能缓存复用 |
| `45011` | 频率限制 | 稍后重试 |
| `-1` | 微信系统繁忙 | 稍后重试 |

## 五、与 Elysia 实现的对照

| | Java 侧（本文档） | Elysia（小程序实际使用） |
|:--|:--|:--|
| 位置 | `tj-auth` 的 `AccountController` / `AccountServiceImpl` | `TJ_Project_Mp_Server/src/services/auth.service.ts` |
| 接口 | `POST /auth/v2/accounts/wx/login` | `POST /api/auth/wx-login`、`/api/auth/phone-login` |
| token | RS256（网关用公钥验签） | HS256（自己签自己验，Java 侧不参与） |
| 状态 | **保留作学习参考，未打通** | 已实现（缺真实凭据时返回明确错误） |

**为什么小程序最终没走 Java 这条路**：小程序的诉求（微信换取 openid、手机号解密、
微信支付二次签名、独立迭代节奏）与 Java 那套为**服务间通信**设计的栈错配；
分开之后小程序侧的改动不会波及用户端与管理端。
完整理由见 `TJ_Project_Mp_Server/docs/diff-vs-java.md` 与
`TJ_Project_Mp/docs/miniprogram-security.md`。
