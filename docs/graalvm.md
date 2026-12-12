# GraalVM JDK（Docker）使用说明

宿主 JDK 仍是 **Microsoft OpenJDK 25**；本仓库提供一套 **GraalVM JDK 25 容器** 的构建方式，
用于在不改宿主环境的前提下验证 GraalVM 兼容性、使用 Graal JIT，或为将来的 native-image 做准备。

## 1. 镜像与版本

| 项 | 值 |
| --- | --- |
| 镜像 | `ghcr.io/graalvm/jdk-community:25` |
| 实际版本 | GraalVM CE 25.0.2（OpenJDK 25.0.2+10-jvmci-b01） |
| 本地加速 | 国内可直接用镜像站 `ghcr.nju.edu.cn/graalvm/jdk-community:25` 拉取后 `docker tag` 成上面的名字 |

```powershell
docker pull ghcr.nju.edu.cn/graalvm/jdk-community:25
docker tag ghcr.nju.edu.cn/graalvm/jdk-community:25 ghcr.io/graalvm/jdk-community:25
```

## 2. 用 GraalVM 跑 Maven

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
| `D:\tjxj\.m2repo` | `/root/.m2/repository` | Maven 本地仓库（复用宿主缓存） |
| `docker/maven-settings-docker.xml` | `/root/.m2/settings.xml` | 容器内本地仓库路径 |
| `~/.m2/wrapper/dists/apache-maven-*` 下的发行版 | `/opt/maven` | 直接用已下载的 Maven，避免容器内联网下载 |

默认会把 `HTTP_PROXY/HTTPS_PROXY` 指向 `host.docker.internal:7890`（Docker Desktop 到宿主代理）；
代理不可用时加 `-NoProxy`。

脚本固定设置：

```text
JDK_JAVA_OPTIONS=-XX:+EnableDynamicAgentLoading -Djdk.attach.allowAttachSelf=true
```

（Mockito inline mock 在 JDK 25 上需要这两项，否则测试会失败。）

## 3. 已验证

```text
Apache Maven 3.9.16
Java version: 25.0.2, vendor: GraalVM Community, runtime: /usr/lib64/graalvm/graalvm-community-java25
.\docker\scripts\mvn-graalvm.cmd -pl tj-common -am -DskipTests -q compile  -> EXIT=0
```

## 4. 边界与未做的部分

- **不切换服务运行镜像**：`docker/Dockerfile.service` 仍用 `eclipse-temurin` 做 AOT 训练与运行，两者必须同层；
  换成 GraalVM 会改变 AOT 缓存与镜像体积，需要单独验证，暂不做。
- **未启用 native-image**：GraalVM JDK 镜像只含 JDK，不含 native-image 工具链。
  要用时换 `ghcr.io/graalvm/native-image-community:25`，并补 Spring AOT/反射元数据。
- **AOT cache**：GraalVM CE 支持 `-XX:AOTMode/-XX:AOTCacheOutput`，但与训练镜像必须一致；
  目前只在 temurin 镜像链路上启用。
