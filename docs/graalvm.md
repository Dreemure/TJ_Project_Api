# GraalVM 使用说明与可行性评估

> 面向本项目的 14 个 Spring Boot 4 服务（864 个主源码 Java 文件）。
> 本文区分**三种完全不同的"用 GraalVM"**，并给出本项目各自是否值得做。
> JVM 参数层面的调优见 [`jvm-tuning.md`](jvm-tuning.md) —— 那是另一条路，不要混。

---

## 0. 一句话结论

| 用法 | 本项目是否值得 | 风险 |
| :--- | :--- | :--- |
| **A. 用 GraalVM 当 JDK（JIT 模式）** | ✅ **推荐先做** | 极低（换 JDK 而已，不改代码） |
| **B. GraalVM native image（AOT 编译成原生可执行文件）** | ❌ **不建议全量做**，有硬阻塞 | 很高（见 §4） |
| **C. GraalVM 工具集**（`native-image-agent` 等） | ⚠️ 只在真要做 B 时才需要 | 低 |

> ℹ️ **当前状态：本机尚未安装 GraalVM（Phase 1 未执行）。**
> 安装脚本 [`tools/install-graalvm.ps1`](../tools/install-graalvm.ps1) 已就绪并通过校验，
> 但实测环境的网络从 GitHub Releases 拉 320MB 会**中途断开**，多次尝试未能下完。
> 这不影响任何现有功能 —— 项目继续跑在 OpenJDK 25 上（`E:\jdk-25+36`），
> 而基础镜像已参数化，想切换随时可以。脚本现已支持**断点续传 + 重试**，
> 网络好的时候直接重跑即可，会从断点继续而不是重头下载。

**关键判断**：本项目的 native image 阻塞点不在"代码写得不好"，而在
**MyBatis-Plus 这个核心依赖本身对 native image 支持不完整** ——
它被全部 13 个有数据库的服务使用，绕不开。

---

## 1. 三种"用 GraalVM"的区别

很多人把这三件事混为一谈，实际代价差一个数量级：

### A. GraalVM 当 JDK（JIT 模式，又叫 Graal JIT）

就是**换一个 JDK**。代码、依赖、构建方式全不变，还是跑字节码、还是 JIT 编译，
只是把 HotSpot 的 C2 编译器换成 Graal 编译器。

```bash
# 装好 GraalVM 后，JAVA_HOME 指向它，其余照旧
mvn -DskipTests package
java -jar tj-gateway/target/tj-gateway-0.0.1-SNAPSHOT.jar     # 就跑在 GraalVM 上了
```

- **不改一行代码**，不需要任何配置，随时可以换回 OpenJDK；
- 收益：某些负载下峰值吞吐/延迟更好（Graal 编译器在部分场景优于 C2）；
- 风险：几乎为零。**这是"用 GraalVM"最务实的入口。**

### B. GraalVM native image（AOT）

把整个应用（含 Spring、Tomcat/Netty、所有依赖）**提前编译成一个原生可执行文件**。
运行时没有 JVM、没有字节码、没有 JIT。

- 收益：启动从秒级降到几十毫秒、内存占用显著下降（对小实例/Serverless 有意义）；
- 代价：构建期需要静态分析出所有反射/动态代理/JNI 使用点，**漏一个就运行时才炸**；
  构建慢（分钟到十几分钟）、调试困难、部分库根本不支持。

### C. 工具集

`native-image-agent`（跑一遍应用并记录反射使用）、`gu`（组件管理）等。
**只有决定做 B 时才有意义**，平时用不上。

---

## 2. 本项目现状：比你想的更接近，也更远

### 已经有的（说明这个仓库确实考虑过 native）

| 项 | 状态 |
| :--- | :--- |
| `native-maven-plugin` | ✅ **已在根 `pom.xml` 声明**（L112-113），版本由 Spring Boot 4.1.1 parent 管理 |
| `graalvm-reachability-metadata` | ✅ 本地仓库有多个版本（含 1.1.8），说明依赖已配置 |
| Spring Boot 版本 | ✅ 4.1.1，对 native image 有第一方支持（AOT 引擎成熟） |

### 还缺的

| 项 | 状态 | 说明 |
| :--- | :--- | :--- |
| GraalVM 本体 | ❌ **未安装** | 当前 `java` 是 Microsoft OpenJDK 25，不是 GraalVM |
| `native-image` 工具 | ❌ 未安装 | |
| `spring-boot-maven-plugin` 的 native profile | ❌ 未配置 | 光有 plugin 声明不够，还要 `-Pnative` 之类的 profile 与 `process-aot` 绑定 |
| 各服务的反射元数据 | ❌ 完全为空 | 没有任何 `reflect-config.json` / `native-image.properties` |

---

## 3. 依赖的 native 友好度（实测：是否自带 reachability metadata）

检查方式：解开各依赖 jar，看有没有 `META-INF/native-image/` 目录。

| 依赖 | 自带 native 元数据 | 影响 |
| :--- | :--- | :--- |
| `nacos-client` | ✅ 是 | 服务发现/配置在 native 下可用 |
| `seata` | ✅ 是 | 分布式事务可用 |
| `redisson` | ✅ 是 | Redis/分布式锁可用 |
| **`mybatis-plus`** | ❌ **否** | ⛔ **主要阻塞点** |
| **`powerjob`** | ❌ **否** | ⛔ 次要阻塞点 |
| `elasticsearch-java` | ❌ 否 | 需要手写元数据 |
| `knife4j` / `springdoc` | ❌ 否 | 文档功能在 native 下基本要放弃 |
| `canal` | — | 不是应用依赖（独立容器），无影响 |

---

## 4. 为什么 native image 在本项目有硬阻塞

### 4.1 ⛔ MyBatis-Plus 缺 native 元数据（最致命）

**全部 13 个有数据库的服务都依赖它**，而它是反射的重度使用者：

| 用量（实测） | 数量 |
| :--- | ---: |
| `@TableName` 实体 | **67** |
| Mapper 接口 | **61** |
| XML Mapper 文件 | **16** |
| `getDeclaredMethod/Field` 显式反射 | 13 |

MyBatis-Plus 在运行时靠反射：
- 读 `@TableName` / `@TableField` 决定表名与列名；
- 把 `ResultSet` 映射成实体（构造器与 setter 反射）；
- 解析 XML Mapper 里的类型别名；
- 派生 `LambdaQueryWrapper` 的列名（`User::getName` → `name`）——
  这一步依赖**序列化 Lambda 的元信息**，在 native image 下最容易失效。

这些都需要**手写或生成 `reflect-config.json`**，规模是 67 个实体 × 每个的字段/构造器/方法。
而且**不会在构建期报错** —— 编译能过，运行时才抛异常。

### 4.2 ⛔ 动态表名拦截器（运行期改写 SQL）

`MybatisPlusConfig` 里配了 `DynamicTableNameInnerInterceptor`。
它在**运行期**根据上下文改写表名 —— native image 的静态分析无法预测这类行为。

虽然它默认关闭（`tj.mybatis.dynamic-table.enabled: false`），
但只要代码路径存在，就要为它准备元数据。

### 4.3 ⚠️ PowerJob worker 无元数据

定时任务框架靠反射实例化 `Processor` 实现类并发起调度。无元数据 → 需要手写配置。

### 4.4 ⚠️ 工作量与收益严重不匹配

14 个可部署服务，**每个都要单独做 native 构建**（native image 无法跨服务共享 AOT 结果）。
每个服务的构建时间在分钟级，全量构建是**小时级**，而这是个开发/学习环境：

- 收益（启动快、内存小）在这个场景里**不值得**；
- 代价（构建慢、调试难、CI 时间暴涨）**立刻就能感受到**。

### 4.5 一个容易被忽略的点

native image 里**没有 JIT**，所以：
- 长跑、稳态吞吐的场景（正是后端服务）往往**比 JVM 慢**；
- native 的优势集中在"启动即用、短生命周期"（Serverless、CLI、边缘）。

本项目是常驻微服务，**不属于 native 的甜点区**。

---

## 5. 建议的路线

### Phase 1：用 GraalVM 当 JDK（推荐，立刻可做）

#### 本机安装（已提供脚本）

```powershell
# 下载 + 校验官方 SHA256 + 解压，默认装到 E:\graalvm-jdk-25
# 脚本刻意**不修改** JAVA_HOME / PATH —— 改环境变量是开发者自己的决定，
# 脚本擅自改会让"IDE 里到底用的哪个 JDK"变得难以追踪。
powershell -NoProfile -ExecutionPolicy Bypass -File tools/install-graalvm.ps1
```

装完按脚本输出的提示接入：

```powershell
# 方式 A：只对当前终端会话生效（推荐先这样试）
$env:JAVA_HOME = 'E:\graalvm-jdk-25'
$env:PATH = 'E:\graalvm-jdk-25\bin;' + $env:PATH
java -version          # 输出里应出现 "GraalVM"

# 方式 B：IDE（IntelliJ）
#   File → Project Structure → SDKs → Add SDK → JDK → 选 E:\graalvm-jdk-25
```

> ⚠️ 你的机器上 `JAVA_HOME`（`E:\jdk-25+36`）与 PATH 里的 `java`
> （`C:\Program Files\Microsoft\jdk-25.0.0.36-hotspot`）**并不一致**。
> 切换前先确认 Maven / IDE 各自用的是哪个，否则会得到"命令行是 GraalVM、IDE 还是 OpenJDK"的困惑。

#### 容器里切换（已参数化）

`docker/Dockerfile.service` 的基础镜像已经做成 build arg，默认仍是 Temurin：

```bash
# 方式一：命令行覆盖
docker compose build --build-arg JAVA_BASE_IMAGE=ghcr.io/graalvm/jdk-community:25

# 方式二：改 compose 里各服务的 build.args 加一行
#   JAVA_BASE_IMAGE: ghcr.io/graalvm/jdk-community:25
```

用的是 GraalVM 官方镜像：`ghcr.io/graalvm/jdk-community:25`
（含 Graal JIT，Phase 1 只需这个；Phase 2 才需要 `native-image-community:25`）。

> ⚠️ 官方 GraalVM 容器镜像**曾经**发布在 `ghcr.io/graalvm/jdk-community` ——
> 我实测该仓库的 tag 只到 JDK 20，是**旧的**。
> 当前正确来源见 [GraalVM 官方容器镜像文档](https://www.graalvm.org/jdk25/getting-started/container-images/)。
> 换镜像别凭记忆，去文档确认 tag。

**换 JDK 后 compose 里的 `-XX:MaxRAMPercentage` 等参数继续有效**
（GraalVM 也是 HotSpot，cgroup 感知行为与 Temurin 一致）。

#### 验证真的跑在 Graal 编译器上

```bash
java -XX:+PrintFlagsFinal -version 2>&1 | grep -i UseJVMCICompiler
#   UseJVMCICompiler = true  → 走 Graal 编译器，而不是 HotSpot 的 C2
```

#### 回滚

把 `JAVA_HOME` / IDE SDK / build arg 换回原来的即可，零副作用、不改任何代码。

### Phase 2：如果想要 native，先单点试验（不推荐现在做）

选**最不依赖数据库**的服务做试点，把爆炸半径控制住：

| 试点候选 | 原因 |
| :--- | :--- |
| `tj-gateway` | 无数据库、无 MyBatis（已排除 MyBatis）→ **唯一比较现实的候选** |
| `tj-media` | 只有 2 张表，且显式排除了 Redis |

试验步骤：

```bash
# 1) 装 native-image
gu install native-image

# 2) 先跑 agent 收集反射元数据（关键一步，别跳过）
mvn -Pnative spring-boot:process-aot
java -agentlib:native-image-agent=config-output-dir=src/main/resources/META-INF/native-image \
     -jar tj-gateway/target/tj-gateway-0.0.1-SNAPSHOT.jar
#    ⚠️ 必须让应用**跑一遍真实业务流程**（登录、路由转发…），
#       agent 只记录"跑到的路径"，没跑到的代码不会被记录。

# 3) 构建 native 镜像
mvn -Pnative -DskipTests native:compile

# 4) 验证启动时间与内存（这才是你要的收益）
```

**验收标准**：启动时间、常驻内存、以及**功能是否完整**（native 下最容易出的是
"某个接口一调就 500"，因为某处反射没被记录）。

---

## 6. 一句话回答"我后端的 GraalVM 该如何使用"

**先用 GraalVM 当 JDK（换个 `JAVA_HOME`，零风险、有收益），
不要现在去做 native image —— 因为 MyBatis-Plus 没有 native 元数据，
而它被 13 个服务依赖，硬做会让"编译能过、运行时随机 500"成为常态。**

真要做 native，从 `tj-gateway` 单个服务试点，并且**先上 `native-image-agent` 采集元数据**，
不要指望它开箱即用。

---

## 7. 检查清单

Phase 1（换 JDK）：

- [ ] 下载并解压 GraalVM for JDK 25
- [ ] `JAVA_HOME` 指向它，`java -version` 出现 "GraalVM"
- [ ] `mvn -o -DskipTests package` 通过（命令不用改）
- [ ] 起一个服务，功能正常
- [ ] （可选）`UseJVMCICompiler=true` 确认走 Graal 编译器
- [ ] 记录启动时间/内存基线，便于对比

Phase 2（native，暂不建议）：

- [ ] 接受"14 个服务 × 分钟级构建"的 CI 成本
- [ ] 先只做 `tj-gateway`
- [ ] 用 agent 采元数据，并跑完整业务流程
- [ ] 准备为 67 个实体手写/生成 reflect-config（如果扩到有数据库的服务）
- [ ] 评估放弃 Knife4j/springdoc 文档功能（native 下支持很差）
