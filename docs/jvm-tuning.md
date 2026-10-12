# JVM 调优

> 面向本项目的 14 个 Spring Boot 4 服务（JDK 25、容器化、`eclipse-temurin:25-jre` 基础镜像）。
> 本文只讲**在本项目里经过实测验证**的配置，不搬网上的通用清单。

---

## 1. 先说结论：原来的配置有两个问题

改造前，`docker-compose.yaml` 里 14 个服务统一写死了 `JAVA_TOOL_OPTIONS: '-Xmx512m'`，
并且**没有任何容器内存限制**。两个问题：

### 问题一：硬编码 `-Xmx` 让"容器内存限制"失去意义

`-Xmx512m` 是绝对上限，**不看** cgroup 给了多少钱。后果：

- 给容器 `limits.memory: 256m` 而 JVM 要 512MB 堆 → 容器被 **OOMKilled**（`exit 137`），
  而且日志里往往什么都不留（内核直接杀进程），最难排查的一类故障；
- 反过来给容器 8GB 也只用 512MB 堆 —— 资源白给。

**正确做法**：容器给内存上限，JVM 按**比例**要堆（`-XX:MaxRAMPercentage`）。

### 问题二：完全没有内存上限 —— 这个更危险

`limits.memory` 一个都没写，只有 OpenSearch 有 `mem_limit: 1g`。于是容器能看到**宿主机全部内存**。

实测（本机 64GB）：

```
$ java -XX:MaxRAMPercentage=60 HeapProbe
MaxHeapMB=39200          ← 约 39GB 堆！
```

也就是说：**一旦你按"最佳实践"把 `-Xmx512m` 删掉改成 `MaxRAMPercentage`，
却忘了加 `limits.memory`，单个服务会试图要 39GB 堆。** 14 个服务一起启动直接拖垮机器。

> 所以这两件事**必须一起做**：先给容器上限，再按比例要堆。
> 只做一半比不改更危险。

---

## 2. 改造后的配置

### 2.1 每个服务的预算与堆占比

按"进程实际要多少"给，而不是一刀切 512MB：

| 服务 | 内存上限 | 堆占比 | 换算堆 | 为什么这一档 |
| :--- | ---: | ---: | ---: | :--- |
| `tj-gateway` | 640m | 60% | 384MB | 响应式（WebFlux）+ 全站流量入口 + JWT 验签 |
| `tj-course` | 640m | 60% | 384MB | 课程/分类/目录，查询最重的业务服务之一 |
| `tj-learning` | 640m | 60% | 384MB | 8 个 MQ 消费者 + 积分结算，常驻负载高 |
| `tj-trade` | 640m | 60% | 384MB | 下单/订单/退款 + 3 个 MQ 消费者 |
| `tj-search` | 640m | 60% | 384MB | ES 查询与索引同步（5 个消费者） |
| `tj-auth` | 576m | 60% | 346MB | 签发/验签、权限表维护 |
| `tj-exam` | 576m | 60% | 346MB | 题目与考试记录 |
| `tj-user` | 512m | 60% | 307MB | 账号与用户信息，常规 CRUD |
| `tj-pay` | 448m | 60% | 269MB | 支付单与回调，流量峰值型 |
| `tj-promotion` | 448m | 60% | 269MB | 优惠券发放与核销 |
| `tj-data` | 384m | 55% | 211MB | 统计任务，低频 |
| `tj-media` | 384m | 55% | 211MB | 签名与上传协调，本身不搬字节流 |
| `tj-message` | 384m | 55% | 211MB | 短信/站内信 |
| `tj-remark` | 384m | 55% | 211MB | 点赞/评价，最轻 |
| **合计** | **7.0 GB** | | | 原来 14×512MB 堆 + 非堆 ≈ 10~12GB |

### 2.2 统一注入的 JVM 参数

```yaml
JAVA_TOOL_OPTIONS: '-XX:MaxRAMPercentage=60.0 -XX:+ExitOnOutOfMemoryError -Djava.awt.headless=true'
```

| 参数 | 作用 | 为什么需要 |
| :--- | :--- | :--- |
| `-XX:MaxRAMPercentage=60.0` | 堆 = 容器内存上限 × 60% | 剩下 40% 给非堆：metaspace、线程栈、直接内存（Netty/gRPC）、code cache |
| `-XX:+ExitOnOutOfMemoryError` | 堆内 OOM 时**立即退出** | 默认行为是抛 `OutOfMemoryError` 后进程可能"半死不活"：健康检查还通、请求全失败。退出后由编排重启，比僵着好 |
| `-Djava.awt.headless=true` | 无图形环境 | Temurin JRE 默认已是，显式写出避免踩坑 |

### 2.3 为什么不设 `-Xms`

`-Xms` 固定初始堆会在启动时就把内存抓走，容器里通常不需要。
唯一例外：**延迟敏感**的服务可以用 `-XX:InitialRAMPercentage` 与
`MaxRAMPercentage` 取相同值来"预占"，避免运行期扩堆抖动。
本项目的量级不值得，保持默认（约 1.56%）即可。

### 2.4 为什么没换 GC

JDK 25 默认 **G1**，对 200~400MB 的堆完全够用，且延迟表现优于 Serial。
只有堆压到 128MB 以下时 `-XX:+UseSerialGC` 才有意义（省掉 G1 的后台线程与记账开销），
而我们的最小档也有 211MB 堆 —— 不需要。

> ZGC 适合大堆 + 极低停顿（几十 GB 级）。本项目堆只有几百 MB，
> 上 ZGC 只会白吃内存（它需要额外记忆集），**不建议**。

---

## 3. 实测验证

### 3.1 堆换算是否符合预期（容器内实测）

用**你自己的基础镜像** `eclipse-temurin:25-jre` + `--memory` 限定 cgroup，
容器内跑探针读 `Runtime.maxMemory()`：

| 服务档 | cgroup 上限 | 参数 | 实测堆 | 留给非堆 |
| :--- | ---: | :--- | ---: | ---: |
| `tj-data` / `tj-media` / `tj-message` / `tj-remark` | 384m | `MaxRAMPercentage=55` | **204MB** | 180MB |
| `tj-user` | 512m | `MaxRAMPercentage=60` | ~307MB | ~205MB |
| `tj-gateway` / `tj-course` 等 | 640m | `MaxRAMPercentage=60` | **371MB** | 269MB |

### 3.2 关键对照：cgroup 感知确实生效

同一台宿主机（64GB），同一组参数，**只改容器内存上限**：

| 场景 | 实测堆 | 说明 |
| :--- | ---: | :--- |
| 容器 `--memory=384m` | **204MB** | ✅ 按容器上限算 |
| 容器 `--memory=640m` | **371MB** | ✅ 按容器上限算 |
| 宿主机直跑（无 cgroup 限制） | **39200MB** | ⛔ 按宿主机算 —— 约 39GB |

**这三行就是 §1 那两个问题的实测证据**：
- 没有 `limits.memory` 时，`MaxRAMPercentage=60` 会算出 39GB 堆；
- 有了上限，同一个参数就变得安全且可预测。

```bash
# 想自己复现（需要本地有 eclipse-temurin:25-jre）
docker run --rm --memory=384m eclipse-temurin:25-jre \
  java -XX:MaxRAMPercentage=55 -XX:+PrintFlagsFinal -version 2>&1 | grep -i maxheap
```

---

## 4. 怎么调一个服务的内存

1. **先看真实占用**再动，不要凭感觉：
   ```bash
   docker stats --no-stream          # 看 MEM USAGE / MEM LIMIT
   # 或看持续峰值：
   docker stats TJ-course
   ```
   关注两点：**堆**是否接近上限（GC 频繁）、**非堆**是否逼近"上限 − 堆"。

2. **堆不够的信号**：GC 日志里 Full GC 频繁、`OutOfMemoryError: Java heap space`。
   → 提高该服务的 `limits.memory`（堆会按比例自动跟着涨），或单独调高它的 `MaxRAMPercentage`。

3. **非堆不够的信号**：容器被 OOMKilled（`exit 137`）但堆没满、或
   `OutOfMemoryError: Metaspace` / `unable to create native thread`。
   → 提高 `limits.memory`，或**降低**该服务的 `MaxRAMPercentage`（给非堆让位）。

4. **只看某个服务**：
   ```bash
   docker inspect TJ-course --format '{{.State.OOMKilled}} {{.State.ExitCode}}'
   #   true 137 → 确实是被内核 OOM 杀掉的（不是应用自己崩）
   ```

### 打开 GC 日志（排查时用，平时别开）

```yaml
JAVA_TOOL_OPTIONS: '... -Xlog:gc*:file=/tmp/gc.log:time,uptime,level,tags:filecount=5,filesize=10M'
```

---

## 5. 其他有效但本项目暂未启用的手段

| 手段 | 收益 | 为什么暂不做 |
| :--- | :--- | :--- |
| **AppCDS / AOT cache**（`-XX:ArchiveClassesAtExit` + `-XX:SharedArchiveFile`） | 启动快 20~40%，省内存 | 需要在镜像构建期跑一次"预热"；收益对这个规模的开发环境不明显，但**上生产值得做** |
| **分层编译调优**（`-XX:TieredStopAtLevel=1`） | 启动更快 | 会牺牲稳态性能，只适合"启动即销毁"的场景 |
| **`-XX:ActiveProcessorCount=N`** | 限制 JVM 看到的核数 | 容器已按 cgroup 正确上报 CPU；手工限制反而拖慢启动 |

---

## 6. 与 GraalVM 的关系

**JVM 调优和 GraalVM 是两条不同的路**，不要混：

- 本文做的都是 **HotSpot JVM** 上的参数调优 —— 不动构建方式，改几个参数就能受益，风险≈0。
- GraalVM **native image** 是把 Java 提前编译成原生可执行文件，属于**构建方式**的改变，
  代价与门槛高得多，且本项目有**硬阻塞**。

可行性评估与结论见 [`graalvm.md`](graalvm.md) —— 直接给结论：
**本项目不适合全量转 native image，但可以用 GraalVM 的 JIT 模式作为 JDK 替代（低风险、有收益）。**
