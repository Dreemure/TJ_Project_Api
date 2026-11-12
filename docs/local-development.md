# 本地开发环境（Docker Compose）

> `docker/docker-compose.yaml` 包含本地中间件、Java 服务和运维工具。
>
> ⚠️ 本文的命令**不要**在生产机上跑。所有默认口令都是开发用的弱口令。

---

## 1. 前置条件

- JDK 25（本地调试业务服务用）
- Docker Desktop，或 Docker Engine + Compose v2

> 用 `docker compose`（v2），不是老的 `docker-compose`：
> `docker-compose.yaml` 第 1 行用了 Compose Spec 的 `name: tj_Project` 顶层键，
> 这个键老版本的 `docker-compose` 不认识。

---

## 2. 启动

本地 Docker 测试脚本集中在 [docker/scripts](../docker/scripts/README.md)。推荐先用脚本启动基础设施，减少手工输入和 Compose 文件选错的情况。

```powershell
pwsh -File docker/scripts/start-local.ps1
pwsh -File docker/scripts/validate-local.ps1
```

需要停止环境时使用：

```powershell
pwsh -File docker/scripts/stop-local.ps1
```

```bash
cd docker

# 只起基础设施（推荐）：业务服务在宿主机用 IDE 或 jar 跑
docker compose up -d tj-mysql powerjob-mysql tj-redis tj-mp-redis tj-elasticsearch tj-rabbitmq \
    tj-canal tj-canal-adapter tj-nacos tj-seata-server tj-powerjob tj-sentinel

# 起全部（含 15 个业务服务的容器版本 —— 但**必须先构建出所有 jar**，见下）
docker compose up -d
```

### ⚠️ 关于"业务服务也在 compose 里"这件事

compose 文件里**确实定义了全部 15 个业务服务**（`tj-gateway` / `tj-auth` / `tj-user` /
`tj-course` / `tj-learning` / `tj-exam` / `tj-media` / `tj-message` / `tj-pay` / `tj-trade` /
`tj-search` / `tj-remark` / `tj-promotion` / `tj-data` / `tj-aigc`），每个都是 `build:` 出来的镜像。

它们的 Dockerfile（`docker/Dockerfile.service`）里是：

```dockerfile
ARG JAR_FILE                    # 没有默认值
COPY ${JAR_FILE} app.jar        # 源路径相对于构建上下文（= 仓库根目录）
```

**没有构建出 jar 就 `docker compose up -d`，会在 `COPY` 这一步失败**。
所以两条路二选一：

| 想怎么跑 | 怎么做 |
| :--- | :--- |
| **业务服务在宿主机**（日常开发，推荐） | 按上面第一条命令只起基础设施；业务服务用 IDE / `java -jar` 起 |
| **业务服务也在容器里** | 先 `mvn clean install -DskipTests` 产出全部 jar，再 `docker compose up -d` |

### 各服务的 jar 路径

| compose 服务 | 构建的 jar |
| :--- | :--- |
| `tj-message` | `tj-message/message-service/target/message-service-0.0.1-SNAPSHOT.jar` |
| `tj-pay` | `tj-pay/pay-service/target/pay-service-0.0.1-SNAPSHOT.jar` |
| 其余 13 个 | `<模块>/target/<模块>-0.0.1-SNAPSHOT.jar` |

> 这就是 `.dockerignore`（79 行）为什么写成那个形状：它是 `*` 全排除，
> 再逐模块 4 步放行 `!<模块>/` → `<模块>/*` → `!<模块>/target/` → `<模块>/target/*` →
> `!<模块>/target/<artifact>.jar`，**精确放行 15 个 jar**。
> 直接用整个仓库当上下文会有 2GB+ 的产物，构建会被 CANCELED。

### 启动顺序

```
MySQL / Redis / RabbitMQ / ES           （基础设施，有健康检查）
        ↓
Nacos（需 MySQL 建好 nacos 库）
        ↓
tj-nacos-init（一次性）发布 Nacos 配置
        ↓
tj-es-init（一次性）建 course 索引
        ↓
auth-service → gateway-service → 其它业务服务
```

- `tj-nacos-init` 与 `tj-es-init` 都是**一次性任务**（`restart: 'no'`），跑完即退出，`ps -a` 里看到 `Exited (0)` 是正常的。
- Canal Adapter 等待 Canal 健康且 `tj-es-init` 成功退出后才启动。初始化失败时，先查看 `docker compose logs tj-es-init`，修复 mapping 后再启动。
- TSDB 在 Compose、实例文件和 K8s 中统一为 `false`，保留本地学习环境的既有设置。它保存表结构历史，不负责清理消费位点；需要回放历史 DDL 时应配置并开启，见 [Canal 官方说明](https://github.com/alibaba/canal/wiki/tablemetatsdb)。

---

## 3. 基础设施清单

| 组件 | 宿主端口 | 凭据 / 说明 |
| :--- | :--- | :--- |
| MySQL 8 | `3306` | `root/root`；业务库 + Nacos + Seata + Canal |
| MySQL（PowerJob 专用） | `3307` | 库 `powerjob-daily`，用户 `powerjob` |
| Java 服务 Redis 7 | `6379` | 缓存、分布式锁、权限表（`auth:privileges`） |
| 小程序 BFF Redis 7 | `127.0.0.1:6380` | 会话、令牌吊销、限流和微信凭据缓存 |
| RabbitMQ | `5672` / 管理台 `15672` | `admin/admin123`（**不是 `guest/guest`**） |
| Elasticsearch | `9200` | 自建镜像（装了 IK 分词），`xpack.security` 关闭 |
| Nacos 3.1.1 | `8848`，控制台 `8849`→8080，gRPC `9848`/`9849` | `nacos/nacos` |
| Seata Server | `8091`，控制台 `7091` | 分布式事务 |
| PowerJob Server | `7700` | 调度中心 |
| Sentinel Dashboard | `8858` | `sentinel/sentinel` |
| Canal Server | `11111` | MySQL → ES 同步 |
| Canal Adapter | **无宿主端口** | 只在 `tj-spring` 网络内可达 |
| SkyWalking OAP / UI | `11800`、`12800` / UI `8088` | 链路追踪 |
| Graylog | `9000`、`12201/udp`、`1514/udp` | 全局日志（自带 OpenSearch + Mongo） |
| Nginx Proxy Manager | `8080`、`443`、`81` | 反向代理 |
| Node 25（工具容器） | 无 | `command: sleep infinity`，进去跑脚本用 |

### 几个容易踩的点

1. **Graylog 不用主 ES**：它自带 `tj-graylog-opensearch`（OpenSearch 2.11）+ `tj-graylog-mongodb`（Mongo 6）。
   主 `tj-elasticsearch` 只服务搜索与 SkyWalking。
2. **gRPC 端口（11011-11023）没有被 publish**。compose 里业务服务只映射了 HTTP 端口，
   gRPC 只在 `tj-spring` 网络内可达。所以"本机 gRPC 端口被占用"这种问题只会在
   **业务服务跑在宿主机**时出现。
3. **RabbitMQ 的管理账号是 `admin/admin123`**。`guest` 只允许从 broker 本机 loopback 登录，
   从宿主机打 `127.0.0.1:15672` 会被拒（实测 401 `not_authorized`）。

---

## 4. 数据库初始化

两个 SQL 通过 `docker-entrypoint-initdb.d` 挂载，**只在数据卷为空（首次启动）时执行一次**：

| 文件 | 建什么 |
| :--- | :--- |
| `db/schema.sql` | **14 个业务库 / 71 张表**（含种子数据），详见 [`database.md`](database.md) |
| `db/nacos-seata.sql` | `nacos` 库（10 张表 + 默认管理员 nacos/nacos）与 `seata` 库（4 张事务表） |

> ⚠️ **改 SQL 文件不会自动生效**。表结构变更要在运行中的 MySQL 里手动补 DDL；
> 要重来一遍就 `docker compose down -v` 再 `up -d`（`-v` 会删数据卷，数据全丢）。

---

## 5. 环境变量清单

服务的端口、gRPC 通道地址、数据源地址在 Nacos 配置里都写成 `${环境变量:默认值}`，例如：

```yaml
spring:
  grpc:
    client:
      channel:
        user-service:
          target: ${TJ_GRPC_USER_TARGET:static://127.0.0.1:11012}
```

**默认值对应"服务在宿主机跑、基础设施在 Docker"** 的现状，所以那种情况下什么都不用配。
一旦把业务服务也放进 compose（同一个 `tj-spring` 网络），容器里的 `127.0.0.1` 指的是容器自己，
就必须覆盖这些变量：

```yaml
services:
  tj-user:
    image: tj/tj-user:dev
    environment:
      NACOS_SERVER: tj-nacos:8848
      TJ_MYSQL_HOST: tj-mysql
      TJ_REDIS_HOST: tj-redis
      TJ_RABBITMQ_HOST: tj-rabbitmq
      TJ_GRPC_USER_PORT: 11012                    # 我监听的 gRPC 端口
      TJ_GRPC_AUTH_TARGET: static://tj-auth:11011 # 我要连的下游（static:// 前缀必须保留）
      # …需要哪个下游就加哪个，共 11 个通道，见 grpc.md
```

可直接复用的变量：

| 变量 | 含义 |
| :--- | :--- |
| `NACOS_SERVER` | Nacos 地址；不传就是 `127.0.0.1:8848` |
| `TJ_MYSQL_HOST/PORT/USERNAME/PASSWORD` | 数据源 |
| `TJ_REDIS_HOST/PORT` | Redis |
| `TJ_RABBITMQ_HOST/PORT/USERNAME/PASSWORD` | RabbitMQ |
| `TJ_POWERJOB_HOST/PORT` | PowerJob |
| `TJ_ELASTICSEARCH_URIS` | ES 地址 |
| `TJ_GRPC_<服务名>_PORT` | **我自己**监听的 gRPC 端口 |
| `TJ_GRPC_<下游>_TARGET` | **我要连**的下游地址 |

要点：

1. **用 compose 服务名，不要用 `container_name`**：`tj-user` 是网络 DNS 别名，改容器名不影响它。
2. **两类 gRPC 变量别混**：`_PORT` 是我监听哪个端口，`_TARGET` 是我连谁。
3. **端口映射**：同网络内互调**不需要** `ports`；只有宿主机或外部要访问时才映射。
4. **生产密钥必须由环境提供**：`TJ_JWT_PRIVATE_KEY` / `TJ_JWT_PUBLIC_KEY` 指向容器里的挂载文件，
   并保持 `allow-default-key: false`。本地直接运行 auth 服务时使用 `local` profile，才会加载
   `classpath:keys/` 下的开发密钥。
5. **优先级**：命令行 `--xxx` / `-D` > **环境变量** > Nacos 配置 > 本地 `application.yaml`。
6. **公共变量只写一处**：用 compose 的 YAML 锚点或 `.env` / `env_file`：

   ```yaml
   x-common-env: &common-env
     NACOS_SERVER: tj-nacos:8848
     TJ_MYSQL_HOST: tj-mysql
     TJ_REDIS_HOST: tj-redis
     TJ_RABBITMQ_HOST: tj-rabbitmq

   services:
     tj-user:
       environment:
         <<: *common-env
         TJ_GRPC_USER_PORT: 11012
   ```

---

## 6. 验证环境是否就绪

```bash
cd docker
docker compose ps -a          # 看基础设施是否 healthy、一次性任务是否 Exited (0)

# Nacos 就绪
curl -fsS http://127.0.0.1:8848/nacos/v1/ns/operator/metrics | grep status   # 期望 UP

# ES 索引建好（tj-es-init 已退出）
curl -fsS 'http://127.0.0.1:9200/_cat/indices?v' | grep course

# RabbitMQ 管理台
#   浏览器打开 http://127.0.0.1:15672，用 admin / admin123 登录
```

> Nacos 3.x 移除了 v1 的就绪端点（返回 410），上面这条 `operator/metrics` 是目前可用的口径 ——
> `docker/nacos/import-nacos.ps1` 与 Nacos 容器自己的健康检查用的都是它。

---

## 7. 常用维护命令

```bash
cd docker
docker compose ps -a                 # 全部服务（含已退出的一次性任务）
docker compose logs -f tj-nacos      # 跟日志
docker compose restart tj-rabbitmq   # 重启单个服务
docker compose up -d --force-recreate tj-nacos-init   # 重新发布 Nacos 配置
docker compose down                  # 停止（保留数据卷）
docker compose down -v               # 停止并删数据卷（下次 up 会重跑初始化 SQL）
```

### 两个一次性任务怎么重跑

| 任务 | 命令 | 说明 |
| :--- | :--- | :--- |
| `tj-nacos-init` | `docker compose up -d --force-recreate tj-nacos-init` | 把 `docker/nacos/*.yaml` 全量推到 Nacos，逐条读回校验，不一致就非 0 退出 |
| `tj-es-init` | `docker compose up -d --force-recreate tj-es-init` | 建/校验 `course` 索引 mapping（IK 分词、`sold`/`teacher` 数值化、日期格式） |

两者都幂等，可以随时重跑。也可以脱离容器手动跑：

```powershell
pwsh -File docker/nacos/import-nacos.ps1 -Server http://127.0.0.1:8848
pwsh -File docker/elasticsearch/init-course-index.ps1 -EsUri http://127.0.0.1:9200
```

### 配置边界说明

| 位置 | 现象 |
| :--- | :--- |
| `docker-compose.yaml` 中的 PowerJob 说明 | Compose 只启动 PowerJob Server，任务需要在控制台创建，处理器和参数见 `docker/powerjob/README.md` |
| `docker/seata/application.yml` | Seata Server 使用 Nacos 注册，课程和题库客户端也使用 Nacos 发现，`service.default.grouplist` 已移除，避免把 file registry 的固定地址当成当前连接路径 |
| `tj-powerjob` 服务 | 学习环境使用镜像默认数据库参数。正式环境应通过外部配置覆盖数据库连接和账号，不把镜像默认值当作生产配置 |
