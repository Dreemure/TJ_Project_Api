# 内部 PKI（mTLS 证书）运维说明

> **当前修订**：叶证书默认 90 天；已加入本地 CRL、按服务隔离的运行时证书目录，
> 以及 `manage-internal-crl.ps1` 的生成、吊销和到期检查能力。
> 完整安全启动流程见 [`../../docs/security-hardening.md`](../../docs/security-hardening.md)。

> 生成脚本：[`gen-internal-pki.ps1`](gen-internal-pki.ps1)
> 落地步骤：[`../../docs/security-rollout.md`](../../docs/security-rollout.md)
> 风险分析：[`../../docs/internal-tls.md`](../../docs/internal-tls.md)

---

## 1. 这是什么 / 解决什么

一套**私有 CA + 每服务一张证书**的 PKI，用来给 HTTPS 覆盖不到的两跳做传输加密与身份互认：

| 链路 | 现状 | 上了之后 |
| :--- | :--- | :--- |
| 网关 → 业务服务的 HTTP | 明文 | TLS（可选 mTLS） |
| 服务 ↔ 服务的 gRPC | 明文，且 `user-info` 是**明文 JSON 且服务端零校验** | mTLS —— 只有持受信证书的服务能调通 |

**为什么"每服务一张证书"而不是共用一张**：证书里的 CN/SAN 就是**服务身份**。
共用一张等于所有服务共用一个身份，任何一个容器被攻破就能冒充全部 —— 那正是要防的
（谁能连上 gRPC 端口就能伪造任意用户）。分成每服务一张之后，被攻破的 `remark-service`
无法冒充 `auth-service`。

**为什么用私有 CA 而不是自签证书**：自签证书之间无法互相验证，只能把每张证书的指纹
逐个配到每个服务里 —— 新增一个服务就要改所有已有服务的配置。有 CA 之后，
每个服务只信任**一张** CA 证书，就能验证任意对端。

---

## 2. 生成

```powershell
# 幂等：已存在的证书会跳过
powershell -NoProfile -ExecutionPolicy Bypass -File docker/tls/gen-internal-pki.ps1

# 重签（会让已签发的证书全部失效，只在你确实要轮换时用）
powershell -NoProfile -ExecutionPolicy Bypass -File docker/tls/gen-internal-pki.ps1 -Force

# 自定义有效期（天）
powershell -NoProfile -ExecutionPolicy Bypass -File docker/tls/gen-internal-pki.ps1 -Force -Days 365
```

### 为什么必须用 `powershell -File` 而不是直接 `.\gen-internal-pki.ps1`

1. **执行策略**：默认策略下直接执行 `.ps1` 会被拒（"未进行数字签名"），`-ExecutionPolicy Bypass` 绕过。
2. **脚本带 UTF-8 BOM**：Windows PowerShell 5.1 对**没有 BOM** 的 `.ps1` 会按 ANSI 解码，
   中文注释被拆成乱码后会把引号配对搞坏，报一堆莫名其妙的 `Unexpected token`。
   脚本已存为带 BOM 的 UTF-8，**编辑时请保持 BOM**（VS Code 右下角选 "UTF-8 with BOM"）。

---

## 3. 产出物

```
docker/tls/
├── internal-ca.crt      # 内部 CA 证书（公开）—— 所有服务的 truststore
├── internal-ca.key      # ⚠️ 内部 CA 私钥（信任根，绝密）
├── gateway-service.crt  # 各服务证书（公开）
├── gateway-service.key  # ⚠️ 各服务私钥（绝密）
└── …                    # 共 18 张：15 个 Java 服务 + redis / rabbitmq / elasticsearch
```

已确认 `docker/tls/*` 被 `.gitignore` 排除（只放行脚本与本文档）。
用 `git check-ignore -v docker/tls/internal-ca.key` 可随时复核。

### 关键属性（脚本自检会逐张校验）

| 属性 | 取值 | 为什么 |
| :--- | :--- | :--- |
| CN | 服务名（如 `auth-service`） | 同时也是 Nacos 服务名和 gRPC 通道名 |
| SAN | `<svc>`、`<svc>.tj-spring`、`localhost`、`127.0.0.1` | 包含服务身份、历史别名和本地调试地址 |
| EKU | `serverAuth` **+** `clientAuth` | 只写 serverAuth 是 mTLS 最经典的坑：单向 TLS 正常，切 mTLS 就握手失败 |
| 私钥格式 | **PKCS#8**（`BEGIN PRIVATE KEY`） | Spring Boot 的 PEM bundle 不认 SEC1（`BEGIN EC PRIVATE KEY`） |
| 算法 | CA=RSA-3072 / 叶子=ECDSA P-256 | CA 只在签发时用（性能无关），叶子在每次握手用（要快、要小） |
| 有效期 | CA 3650 天 / 叶子 90 天 | CA 必须显著长于叶子，否则会出现"叶子没过期但签它的 CA 过期了" |

---

## 4. 自检为什么是脚本的一部分

"生成脚本退出码是 0"和"证书真的能用"是两件不同的事。脚本在签发后逐张验证：

- **链验证**（`openssl verify -CAfile`）
- **SAN 完整性**（少了 `localhost` → 宿主机调试握手失败）
- **EKU 双向**（少了 `clientAuth` → mTLS 失败）
- **私钥是 PKCS#8**（是 SEC1 → Spring Boot 启动失败）

任何一条不过就 `exit 1`，**在你起服务之前**失败，而不是等到运行时看到一句
"对端未提供证书"或"Could not load private key"再回头猜。

---

## 5. 轮换

叶子证书 90 天，CA 3650 天。轮换叶子**不需要停机**，顺序如下：

```powershell
# 1) 重签（-Force）
powershell -NoProfile -ExecutionPolicy Bypass -File docker/tls/gen-internal-pki.ps1 -Force

# 2) 滚动重启各服务（逐个，观察行再下一个）
#    gRPC 是长连接，旧连接不会自动断开 —— 新证书在下一次建连时生效
# 3) 复核
openssl x509 -in docker/tls/auth-service.crt -noout -dates
```

**要点**：

- **CA 不需要重签**（`-Force` 会连 CA 一起重签，那会让所有服务立刻互不信任）。只轮换叶子时，
  删掉目标服务的 `.crt`/`.key` 再跑一次普通生成即可。
- **CA 轮换是大事**：所有服务必须同时换 truststore，否则新旧 CA 签发的证书互相验不过。
  需要双 CA 过渡期（truststore 同时信任新旧两张 CA）—— 那属于真正的 PKI 运维，本脚本不覆盖。
- 到期告警建议设在 **30 / 14 / 7 / 1 天**（生产上证书过期导致的故障几乎全是"没人盯着"）。

---

## 6. 生产环境注意事项

| 项 | 现在（开发） | 生产 |
| :--- | :--- | :--- |
| 私钥存放 | 仓库外的 `docker/tls/` | Vault / KMS / 云 Secrets Manager，部署时下发 |
| `internal-ca.key` | 留在工作目录 | **签发完就移走**（或根本不落地，由 Vault 直接签） |
| 分发方式 | 挂载目录 | 卷挂载 / init container 拉取，不进镜像 |
| 有效期 | 90 天 | 自动轮换并持续发布 CRL（cert-manager/Vault 之类） |
| CA 分离 | 单一内部 CA | 内部服务与外部合作方**用不同 CA**（信任域隔离） |

> ⚠️ `internal-ca.key` 泄露 = 任何人都能签发被所有服务信任的证书 = 可以冒充网关，
> 从而伪造 `user-info` 拿到任意用户身份。它是这套体系里唯一真正的秘密。
