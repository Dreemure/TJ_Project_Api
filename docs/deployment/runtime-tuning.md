# JVM 调优

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：JDK 25 容器的内存、GC、OOM 参数与 AOT cache 配置，以及 GraalVM JDK 容器的使用边界。

> 面向本项目的 15 个 Spring Boot 4 服务（JDK 25、容器化、`eclipse-temurin:25-jre` 基础镜像）。
> 本文只讲**在本项目里经过实测验证**的配置，不搬网上的通用清单。

---

## 1. 先说结论：原来的配置有两个问题

早期部署给 15 个服务统一设置了 `JAVA_TOOL_OPTIONS: '-Xmx512m'`，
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
却忘了加 `limits.memory`，单个服务会试图要 39GB 堆。** 15 个服务一起启动直接拖垮机器。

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

可使用当前 JVM 的启动日志和 Pod 内存限制复核，再按工作负载独立调整。

---

## 4. 怎么调一个服务的内存

1. **先看真实占用**再动，不要凭感觉：
   ~~~bash
   kubectl -n tj top pods             # 集群装有 Metrics Server 时
   kubectl -n tj describe pod <pod>   # 查看资源限制与终止原因
   ~~~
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

## 5. 其他启动与运行时手段

| 手段 | 收益 | 项目配置 |
| :--- | :--- | :--- |
| **JDK 25 AOT cache**（`-XX:AOTCache`） | 缓存类加载、链接和初始方法画像，缩短启动预热 | 构建镜像时离线训练，镜像构建通过严格加载检查后才会完成 |
| **分层编译调优**（`-XX:TieredStopAtLevel=1`） | 启动更快 | 会牺牲稳态性能，只适合"启动即销毁"的场景 |
| **`-XX:ActiveProcessorCount=N`** | 限制 JVM 按 CPU 核数初始化的线程池 | Kubernetes 学习环境设置为 4，降低大核数节点上的线程内存开销 |

### JDK 25 AOT cache（本项目已启用）

运行参数由 Kubernetes 统一注入：

```text
-XX:AOTCache=/app/aot/app.aot
```

构建流程在 [`docker/Dockerfile.service`](../../docker/Dockerfile.service) 中：

1. JDK 阶段用 `jar` 拆开 Spring Boot fat Jar。
2. 训练阶段和最终镜像从同一个 Temurin 25.0.5+8 JRE 阶段继承。训练在隔离网络的环境里生成 `/app/aot/app.aot`，以 Spring context refresh 为目标。依赖外部中间件的服务可能只录到部分启动过程，构建日志会记录训练退出码。
3. 最终镜像用应用的完整 classpath 和 `-XX:AOTMode=on -Xlog:aot=info` 检查缓存能否加载。检查失败会中断镜像构建。

这里必须使用普通 classpath（`classes.jar + lib/*.jar`），不能直接
`java -jar app.jar`。实测 JDK 25 + Spring Boot 4 在复用缓存时，嵌套 Jar 启动器
会因 `CodeSource` 丢失而抛出 NPE。改为普通 classpath 后可以保留
`AOTClassLinking`，加载日志会显示 `Using AOT-linked classes: true`。

AOT cache 不是跨版本通用的文件：

- 训练和生产运行需要相同的 Java 运行时文件。即使 Temurin JDK 和 JRE 的构建号相同，二者的 `lib/modules` 也可能不同。
- 应用 Jar、依赖或 Java 运行时变化后，重新构建镜像和缓存。
- 训练与默认 Kubernetes 配置都使用 `-XX:ActiveProcessorCount=4`。在目标 CPU 架构上构建相应镜像。

验证 Pod 时可临时在 `JDK_JAVA_OPTIONS` 里追加 `-XX:AOTMode=on -Xlog:aot=info`，用启动日志确认 `Using AOT-linked classes: true`。对照组用同一镜像和资源限制，将 `AOTMode` 改为 `off`。分别比较容器启动到 Pod Ready 的时间和 Spring Boot 的启动耗时。

2026-11-19 在单节点 kind 学习集群对网关和课程服务各测了一次开、关。两组都使用同一份试点镜像 `aot-runtime-v1`，开启组的 Pod 均确认加载了预链接类。

| 服务 | Spring Boot 启动（关 → 开） | Pod Ready（关 → 开） |
| :--- | :--- | :--- |
| 网关 | 3.564 秒 → 1.914 秒 | 5 秒 → 5 秒 |
| 课程 | 6.910 秒 → 5.665 秒 | 10 秒 → 10 秒 |

两种模式在相同的探针检查轮次就绪。Spring 启动日志记录的耗时更细，这组单次结果只代表本次试点。

这份构建期缓存属于“基线训练”，已经能覆盖 Spring、HTTP/Netty、代理和大部分
框架类的加载。若要把收益继续做大，可在发布流水线里启动应用并跑一遍真实业务流量，
再把生成的 `/app/aot/app.aot` 替换进镜像。

---

## 6. 与 GraalVM 的关系

**JVM 调优、JDK AOT cache 和 GraalVM native-image 是三条不同的路**：

- 内存、GC、OOM 参数属于 **HotSpot JVM** 调优，不改构建方式；
- JDK 25 AOT cache 仍然运行 HotSpot/JVM，只把类加载和部分预热结果缓存下来，
  需要改变镜像构建流程，但不要求反射元数据；
- GraalVM **native image** 是把 Java 提前编译成原生可执行文件，属于**构建方式**的改变，
  代价与门槛高得多，且本项目有**硬阻塞**。

可行性评估与结论见 [GraalVM 原生镜像](#7-graalvm-原生镜像) —— 直接给结论：
**本项目不适合全量转 native image；如需缩短 JVM 启动时间，优先使用已经启用的
JDK 25 AOT cache。**

---

## 7. GraalVM 原生镜像

（2026-12-13 由旧 `docs/deployment/runtime-tuning.md` 并入）本节说明 GraalVM JDK 容器的使用方式，以及原生镜像在本项目的边界。

宿主 JDK 仍是 **Microsoft OpenJDK 25**；本仓库提供一套 **GraalVM JDK 25 容器** 的构建方式，
用于在不改宿主环境的前提下验证 GraalVM 兼容性、使用 Graal JIT，或为将来的 native-image 做准备。

### 7.1 镜像与版本

| 项 | 值 |
| --- | --- |
| 镜像 | `ghcr.io/graalvm/jdk-community:25` |
| 实际版本 | GraalVM CE 25.0.2（OpenJDK 25.0.2+10-jvmci-b01） |
| 本地加速 | 国内可直接用镜像站 `ghcr.nju.edu.cn/graalvm/jdk-community:25` 拉取后 `docker tag` 成上面的名字 |

```powershell
docker pull ghcr.nju.edu.cn/graalvm/jdk-community:25
docker tag ghcr.nju.edu.cn/graalvm/jdk-community:25 ghcr.io/graalvm/jdk-community:25
```

### 7.2 用 GraalVM 跑 Maven

```powershell
# 编译某个模块（-pl/-am 等参数原样透传给 Maven）
.\docker\scripts\mvn-graalvm.cmd -pl tj-common -am -DskipTests compile

# 跑测试
.\docker\scripts\mvn-graalvm.cmd -pl tj-auth,tj-common -am test

# 用了 .ps1 直接调用时，如果本机执行策略禁止脚本：
powershell -NoProfile -ExecutionPolicy Bypass -File .\docker\scripts\mvn-graalvm.ps1 -pl tj-common -am test
```

容器内的挂载：

| 宿主 | 容器 | 用途 |
| --- | --- | --- |
| 仓库根目录 | `/workspace` | 源码 |
| `%USERPROFILE%\.m2repo` | `/root/.m2/repository` | Maven 本地仓库（复用宿主缓存） |
| `docker/maven-settings-docker.xml` | `/root/.m2/settings.xml` | 容器内本地仓库路径 |
| `~/.m2/wrapper/dists/apache-maven-*` 下的发行版 | `/opt/maven` | 直接用已下载的 Maven，避免容器内联网下载 |

默认会把 `HTTP_PROXY/HTTPS_PROXY` 指向 `host.docker.internal:7890`（Docker Desktop 到宿主代理）；
代理不可用时加 `-NoProxy`。

脚本固定设置：

```text
JDK_JAVA_OPTIONS=-XX:+EnableDynamicAgentLoading -Djdk.attach.allowAttachSelf=true
```

（Mockito inline mock 在 JDK 25 上需要这两项，否则测试会失败。）

### 7.3 已验证

```text
Apache Maven 3.9.16
Java version: 25.0.2, vendor: GraalVM Community, runtime: /usr/lib64/graalvm/graalvm-community-java25
.\docker\scripts\mvn-graalvm.cmd -pl tj-common -am -DskipTests -q compile  -> EXIT=0
```

### 7.4 边界与未做的部分

- **不切换服务运行镜像**：`docker/Dockerfile.service` 仍用 `eclipse-temurin` 做 AOT 训练与运行，两者必须同层；
  换成 GraalVM 会改变 AOT 缓存与镜像体积，需要单独验证，暂不做。
- **未启用 native-image**：GraalVM JDK 镜像只含 JDK，不含 native-image 工具链。
  要用时换 `ghcr.io/graalvm/native-image-community:25`，并补 Spring AOT/反射元数据。
- **AOT cache**：GraalVM CE 支持 `-XX:AOTMode/-XX:AOTCacheOutput`，但与训练镜像必须一致；
  目前只在 temurin 镜像链路上启用。
