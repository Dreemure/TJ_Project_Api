# PowerJob 定时任务：创建、验证与排错（完整手册）

> **一句话前提**：PowerJob 的任务**不会**因为代码里有 `@Component` 处理器就自动存在 ——
> 不建任务 = 定时任务**永不触发**，而且**不报错**（本项目里最难发现的一类静默失效）。
>
> 这里原来有一个自动建任务的脚本 `init-powerjob-jobs.ps1`，按项目负责人要求**已移除**，
> 改为本文档 + 控制台手工创建。脚本删除前实测得到的关键事实都保留在下面，避免重走弯路。

---

## 1. 控制台入口

| 项   | 值                                                                                                    |
| ---- | ----------------------------------------------------------------------------------------------------- |
| 地址 | `http://127.0.0.1:7700`                                                                               |
| 账号 | `ADMIN` / `powerjob_admin`（本仓库 `docker/docker-compose.yaml` 启动的 server）                       |
| 容器 | `TJ-powerjob`（镜像 `powerjob/powerjob-server:latest`），DB 为 `powerjob-mysql` 里的 `powerjob-daily` |

---

## 2. 第一步：让「应用」先出现

PowerJob 的任务必须挂在某个**应用**下，而应用是这样产生的：

> **服务启动时，worker 会用 Nacos 配置里的 `powerjob.worker.app-name` 向 server 注册，
> 注册成功的同时 server 会自动创建同名应用。**

所以正确顺序是：**先启动服务 → 控制台出现应用 → 再建任务**。

判断应用有没有注册上，看服务日志（未注册时会**持续刷**这两行，但**不影响服务运行**）：

```
ERROR t.p.w.b.d.PowerJobServerDiscoveryService - [PowerJobWorker] assert appName failed, this appName is invalid, please register the appName course-service first.
WARN  t.p.w.b.d.PowerJobServerDiscoveryService - [PowerDiscovery] assertAppName in discovery stage failed, msg: app(exam-service) is not registered! Please register the app in oms-console first.
```

> 这两行出现在 13 个健康服务的日志里是**正常现象**（只要你还没在控制台建应用/任务）。
> 它**不是**启动失败的原因 —— 别去追它。

对应关系（应用名 = 各服务 Nacos 配置里的 `powerjob.worker.app-name`）：

| 应用名              | 由哪个服务启动时注册                          |
| ------------------- | --------------------------------------------- |
| `course-service`    | tj-course                                     |
| `learning-service`  | tj-learning                                   |
| `message-service`   | tj-message                                    |
| `pay-service`       | tj-pay（需先配商户凭据，见 `PayConfig` 注释） |
| `promotion-service` | tj-promotion                                  |
| `remark-service`    | tj-remark                                     |
| `trade-service`     | tj-trade                                      |
| `exam-service`      | tj-exam                                       |
| `data-service`      | tj-data                                       |

---

## 3. 第二步：创建 10 个定时任务(要进入对应应用)

控制台路径：**应用 → 选中应用 → 新建任务**

新建任务时的关键字段填写：

| 字段                        | 填什么                   | 说明                                                                                  |
| --------------------------- | ------------------------ | ------------------------------------------------------------------------------------- |
| 任务名称                    | 见下表                   | 任意，建议与下表一致便于排查                                                          |
| 处理器类型                  | **内置 Java 处理器**     | 对应 `processorType = BUILT_IN`                                                       |
| 处理器信息                  | 见下表「处理器 Bean 名」 | **必须与代码里 `@Component("...")` 的名字逐字一致**；没有显式命名的，用类名首字母小写 |
| 执行类型                    | **单机执行**             | `MapProcessor` 自己派发子任务，不需要广播/分片                                        |
| 时间表达式类型              | **CRON**                 |                                                                                       |
| 时间表达式                  | 见下表                   |                                                                                       |
| 任务参数                    | 见下表                   | 可为空                                                                                |
| 实例重试次数 / 任务重试次数 | 0                        | 与本项目语义一致                                                                      |

### 任务清单（10 个）

| 应用                | 任务名建议                | 处理器 Bean 名（`processorInfo`） | cron             | 任务参数         |
| ------------------- | ------------------------- | --------------------------------- | ---------------- | ---------------- |
| `course-service`    | courseFinishedJob         | `courseFinishedProcessor`         | `0 0 1 * * ?`    | —                |
| `learning-service`  | createPointsBoardTable    | `createTableJob`                  | `0 0 1 * * ?`    | —                |
| `learning-service`  | savePointsBoard2DB        | `savePointsBoard2DB`              | `0 0/5 * * * ?`  | —                |
| `learning-service`  | clearPointsBoardFromRedis | `clearPointsBoardFromRedis`       | `0 0 1 * * ?`    | —                |
| `message-service`   | noticeJob                 | `noticeJobProcessor`              | `0 0/1 * * * ?`  | —                |
| `pay-service`       | payOrderCheckJob          | `payOrderCheckHandler`            | `0 0/1 * * * ?`  | `10`（每页条数） |
| `pay-service`       | refundOrderCheckJob       | `refundOrderCheckHandler`         | `0 0/2 * * * ?`  | `10`             |
| `promotion-service` | couponIssueJob            | `couponIssueProcessor`            | `0 0/1 * * * ?`  | —                |
| `trade-service`     | refundRequestJob          | `refundJobHandler`                | `0 0/1 * * * ?`  | `1`（起始页）    |
| `remark-service`    | likedTimesCheckJob        | `likedTimesCheckJob`              | `0/20 * * * * ?` | —                |

**cron 的依据**（老项目 `tianji/` 里的 xxl-job 配置，逐条对应）：

- `tj-course`：`CourseJobHandler` 的 `@XxlJob("courseFinished")`
- `tj-learning`：`PointsBoardPersistentHandler` 的 `@XxlJob("createTableJob")` / `savePointsBoard2DB` / `clearPointsBoardFromRedis`
- `tj-promotion`：`CouponIssueTaskHandler` 的 `@XxlJob("couponIssueJobHandler")`
- `tj-trade`：`RefundJobHandler` 的 `@XxlJob("refundRequestJobHandler")`
- `tj-remark`：`LikedTimesCheckTask` 的 `@Scheduled(fixedDelay = 20000)` → `0/20 * * * * ?`
- `tj-message`：新项目新增的 `NoticeJobProcessor`

---

## 4. 第三步：验证任务真的在跑

1. 控制台 → **任务管理** → 点某任务右侧的 **运行一次** → 在 **实例管理** 里应看到一条 `执行成功` 的实例；
   失败时实例的「结果」里会有处理器抛出的异常堆栈 ✓。
2. 观察「下次触发时间」是否被正确计算（cron 写错时这里是空的 ✗）。
3. 对于 `remark-service` 的点赞数同步：`likedTimesCheckJob` 每 20 秒一次，触发后 Redis 里的点赞增量会被刷进 DB
   （对应老项目 `LikedTimesCheckTask` 的行为）。
4. 若任务一直 `等待资源`：说明**没有可用的 worker 实例** → 回到第 2 节确认应用的「在线机器」数量 > 0 ✓。

---

## 5. 排错速查

| 现象                                                    | 原因                                       | 处置                                                                                                    |
| ------------------------------------------------------- | ------------------------------------------ | ------------------------------------------------------------------------------------------------------- |
| 日志持续刷 `app(xxx) is not registered!`                | 应用还没在控制台存在                       | 属正常；按第 2 节等 service 注册或手工新建应用                                                          |
| 任务建好了但从不触发                                    | cron 为空 / 任务被禁用 / 应用没有在线机器  | 检查任务的「下次触发时间」与应用的「在线机器」                                                          |
| 任务报 `找不到处理器`                                   | `processorInfo` 与代码里的 Bean 名不一致   | 用 `@Component("...")` 的名字；无显式命名时用类名首字母小写                                             |
| 服务启动失败报 `No enum constant ...Protocol.http`      | 配置里 `powerjob.worker.protocol` 写了小写 | 只能是 `HTTP` / `HTTPS`（本项目 `PowerJobProperties` 默认已改为 `HTTP`，且做了 `toUpperCase()` 容错 ✓） |
| 服务启动失败报 `No enum constant ...StoreStrategy.disk` | `powerjob.worker.store-strategy` 写了小写  | 只能是 `DISK` / `FILE`（同上，默认已改 `DISK` + 容错 ✓）                                                |

---

## 6. 脚本删除前实测到的关键事实（省得重走）

> 这些是当时想用 OpenAPI 自动建任务时踩出来的，保留下来备查。

1. **OpenAPI 端点不是 `/job/save`** ✗。从 server 自己的 `/v3/api-docs`（HTTP 200 ✓）读到的是：
   - `POST /openApi/assert?appName=<名>&password=<密码>` —— **只校验已存在的应用**，不会创建 ✗；
     应用不存在时返回 `{"success":false,"message":"PowerJobException: INVALID_APP:xxx","code":"-402"}`
   - `POST /openApi/fetchAllJob?appId=<id>` → 列出该应用的任务（做幂等判断用）
   - `POST /openApi/saveJob`，body 为 `SaveJobInfoRequest`
2. **枚举字段是字符串，不是数字** ✗：`processorType = BUILT_IN`、`timeExpressionType = CRON`、`executeType = STANDALONE`。写 `1/2/1` 会被拒。
3. **`/appInfo/save`、`/appInfo/list` 需要控制台会话** ✗：无会话调用返回 **HTTP 200**，但 body 是
   `{"success":false,"message":"PowerJobAuthException: UserNotLoggedIn","code":"-100"}`
   → **HTTP 200 不代表业务成功**，判成功必须看 body 里的 `success` 字段 ✓（本项目据此改过脚本）。
4. **不要试图直接往 `powerjob-daily.app_info` 插应用** ✗：`powerjob-mysql` 的 `MYSQL_ROOT_PASSWORD`
   只在数据卷**首次初始化**时生效，运行中容器的实际口令与 env 不一致（`Access denied`）。
5. `powerJobSpringWorker` 这个 Bean 由 `tj-common` 的 `PowerJobConfig` 创建，且带
   `@ConditionalOnProperty(prefix="powerjob.worker", name="app-name")` ✓ —— 即**只有配了 `app-name` 的服务**才会启动 worker 并注册应用；没配的服务不会注册，也就不会有对应应用（这是设计如此，不是缺陷）。
