# Java 小程序登录（学习参考）

实际小程序登录由 [TJ_Project_Mp_Api](../../TJ_Project_Mp_Api/docs/architecture.md) 处理，再通过 Java 网关访问业务服务。本文的 Java 登录入口保留作学习参考，不是当前小程序的登录链路。

## 接口

`POST /auth/v2/accounts/wx/login`，网关已放行。请求字段：

| 字段 | 说明 |
| --- | --- |
| type | 3：code 登录；4：手机号登录 |
| code | type=3 必填，每次重新调用 uni.login 获取 |
| phoneCode | type=4 必填，来自 getPhoneNumber 回调 |
| rememberMe | 是否延长会话 |

成功时返回 access token，refresh token 写入 HttpOnly Cookie。

## 当前状态

- code 登录：Java 入口已实现 code2session，并按 `wx_openid` 查询已绑定的学生账号。未绑定账号会提示先完成手机号登录绑定。
- 手机号登录：Java 入口已接入 access_token 获取与服务端缓存，可调用微信手机号接口换取手机号。账号仍要求先存在于 user 表。
- 不凭 openid 自动注册。跨应用身份关联保留 `wx_unionid` 字段，后续可按开放平台账号策略扩展。

手机号登录成功后，带上 access token 的已登录用户可以调用 `POST /auth/v2/accounts/wx/bind`，提交新的 `code` 完成微信账号绑定。绑定前会检查 openid 是否已被其他账号占用；绑定成功后，下一次 code 登录可直接签发天机学堂会话。

这些限制不影响 BFF 的实际登录链路。

## 配置与排查

配置 `tj.wx.miniapp.appid`、`tj.wx.miniapp.app-secret`，对应环境变量 `TJ_WX_APPID`、`TJ_WX_SECRET`。凭据缺失时接口返回配置错误。

| 微信错误码 | 排查 |
| --- | --- |
| 40013 / 40125 | 检查 AppID / AppSecret |
| 40029 / 40163 | code 无效或已使用，重新获取 |
| 45011 / -1 | 频率限制或微信繁忙，稍后重试 |

小程序 request 合法域名须配置 HTTPS 地址。双层 token 和业务转发见 BFF 架构文档。
