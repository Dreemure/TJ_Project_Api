# Seata 使用说明

> **状态**：现行（AT 已接入 course / exam / trade / promotion；跨库事务验收见文末清单）
> **最后核对**：2026-12-13
> **适用**：Seata AT 的接入配置、跨库事务边界与验收步骤；已按客户端接入，改动前先跑文末验收项。

## 业务策略

这份说明记录各条业务链路为什么选择 Seata、RabbitMQ 或本地事务，方便后续修改时保持边界一致。

### 订单创建和优惠券核销

订单创建会同时写交易库和促销库。优惠券核销必须与订单落库同时成功，否则会出现订单不存在但券已经使用，或订单存在但券没有扣减。

这条链路是同步 gRPC 调用，调用方会等待促销服务返回结果，适合由 Seata AT 把交易库和促销库纳入一次全局事务。两个库都要启用数据源代理并建立本库的 `undo_log`。核销 SQL 还要用用户、状态和有效期条件限制并发请求，券模板的 `used_num` 要按实际成功核销的数量更新。

领券和兑换码仍然是 Redis Lua 加 RabbitMQ 的异步链路。它们的目标是削减高峰期写库压力，消费端落库失败时依靠消息重试和消费幂等恢复。

### 支付回调

支付平台回调属于外部系统主动通知。支付服务先验证签名和金额，再把支付单从待支付改为成功。支付成功事件发送到 RabbitMQ 后，交易服务再把业务订单改为已支付并通知课表和搜索服务。

支付服务无法把外部支付平台、交易库和课表库放进同一个 Seata 事务。支付事件发送失败时，支付单会保留未完成通知状态，由补偿任务重投。交易服务只允许待支付到已支付的状态迁移，重复通知不会重复发出订单事件。

### 退款

退款通常先得到处理中结果，稍后才由微信或支付宝回调最终状态。支付服务保存退款单状态，状态变化后发送退款事件。交易服务只允许同意退款或失败恢复到成功的状态迁移，重复或迟到的结果不会把已完成退款改回处理中。

退款渠道查询任务负责补齐外部回调没有到达的情况，退款事件发送失败由退款通知补偿任务重投。课表删除和课程销量更新属于消息消费者，各自处理重复投递。

### 课表变更和课程销量

课表变更和销量更新发生在订单服务提交之后，两个消费者之间也没有同步调用关系。将它们放入订单 AT 会延长数据库锁时间，也无法覆盖 RabbitMQ 已经投递后的消费过程。

学习服务为订单事件记录消费唯一键，并在课表上建立用户和课程的唯一约束。搜索服务的更新可以在消息重投和索引刷新任务中恢复。事件消费者只在允许的状态下写入，重复消息直接返回成功，避免 RabbitMQ 因重复消费不断重试。

### 课程上架和题库关联

课程上架是同步 gRPC 调用，会同时写课程库和题库库，且两个写入必须一起成功。课程服务开启 Seata 全局事务并透传 XID，题库服务接收 XID，两个库通过各自的 `undo_log` 参与 AT 回滚。

### 浏览量、点赞、搜索和 AI 会话

浏览量和点赞属于高频计数，适合先在 Redis 中合并，再按批次写回 MySQL。搜索索引是外部系统，依赖 Canal 和 RabbitMQ 保持最终一致。AI 会话和调用统计分别按会话与统计批次写入自己的库。这些数据都不适合持有订单或课程上架的全局事务锁。

### 选择规则

| 场景 | 方案 | 原因 |
| --- | --- | --- |
| 同步跨库写入，必须一起成功 | Seata AT | 调用链短，能在每个业务库记录回滚信息 |
| 外部回调和异步下游处理 | RabbitMQ、状态条件更新、补偿任务 | 外部系统和消息消费无法被同一个数据库事务回滚 |
| 高并发计数 | Redis 汇总、定时批量落库 | 减少数据库热点写入 |
| 搜索索引 | Canal、RabbitMQ | 索引库是独立系统，只能做最终一致 |
| 会话和调用统计 | 本地事务、Redis 或数据库批处理 | 不影响交易主链路，便于单独限流和清理 |

## 这套部署里各组件的职责

Seata Server 是一个独立的 Spring Boot 应用。它负责协调全局事务，业务服务负责执行自己的本地数据库事务。

Nacos 在这套部署里承担 Seata 的服务注册和发现。Seata Server 启动后把自己的服务实例注册到 Nacos，课程服务和题库服务根据 `default_tx_group` 找到对应的 Seata 集群，再连接 Seata 的 `8091` 端口。

接入 Nacos 是当前项目采用服务发现方案的原因。它支持 Seata 地址变化、多副本 TC 和故障转移。Seata 也支持 `registry.type: file` 加固定 `grouplist`，这种方式适合单节点本地调试，但不会使用 Nacos 的服务发现能力。

## Seata 如何连接 MySQL

Seata Server 连接 `seata` 数据库，保存全局事务、分支事务和全局锁。配置位于 [docker/seata/application.yml](../../docker/seata/application.yml) 的 `seata.store.db`。

课程服务连接 `tj_course`，题库服务连接 `tj_exam`，交易服务连接 `tj_trade`，促销服务连接 `tj_promotion`。每个参与 AT 事务的业务库都要有自己的 `undo_log` 表。Seata 数据源代理会在业务库的本地事务中保存回滚信息，回滚时由对应业务服务读取本库的 `undo_log` 恢复数据。

初始化脚本已经创建 `seata` 库、Seata 的四张协调表，以及课程库、题库、交易库和促销库的 `undo_log`。新环境启动时由 MySQL 初始化脚本执行。已有数据卷需要单独检查缺失的表。

## 当前配置

Docker 和 Kubernetes 都把 [docker/seata/application.yml](../../docker/seata/application.yml) 挂载到 Seata 2.5 镜像的 `resources` 目录。这是运行时唯一的配置来源，避免同时维护 `registry.conf`、`file.conf` 和 Spring Boot 配置导致实际生效值不一致。项目镜像由 [docker/seata/Dockerfile](../../docker/seata/Dockerfile) 在 `/lib/jdbc` 放入 MySQL 驱动，否则 Seata 的数据库存储模式无法启动。

课程、题库、交易和促销服务都使用下面的配置关系。

```yaml
seata:
  enabled: true
  enable-auto-data-source-proxy: true
  data-source-proxy-mode: AT
  tx-service-group: default_tx_group
  registry:
    type: nacos
  service:
    vgroup-mapping:
      default_tx_group: default
```

`default_tx_group` 是业务服务使用的事务组名称，`default` 是 Seata Server 注册的集群名称。两边必须一致。客户端不再填写 `service.default.grouplist`，地址由 Nacos 返回。

`enable-auto-data-source-proxy` 和 `data-source-proxy-mode: AT` 让 Seata 接管业务服务的数据源。没有数据源代理，业务 SQL 不会生成 `undo_log`，Seata 也无法为 AT 事务建立分支。

本地启动顺序应保持为 MySQL、Nacos、Seata Server、Nacos 配置发布、课程和题库服务。配置发布可以使用 `docker/nacos/import-nacos.ps1`。启动后检查 Nacos 服务列表中是否出现 Seata 实例，再检查课程和题库日志里是否完成 RM、TM 注册。

## 目前可以使用 Seata 的链路

课程上架最适合接入 AT。课程服务会写入课程库，同时通过 gRPC 让题库服务保存课程目录和题目的关联。目标链路是课程库和题库库处于同一个全局事务中，任一服务失败时两个库一起回滚。

课程上架入口已经使用 `@GlobalTransactional`。课程服务的 gRPC 客户端拦截器负责发送 XID，题库服务的 gRPC 服务端拦截器负责接收并绑定 XID，两个数据源都启用了 AT 代理。原来放在 `copySubject2Draft()` 上的注解已经移除，因为它只覆盖下架时的一段逻辑，而且同一个类中的直接调用无法经过 Spring 代理。相关代码见 [CourseDraftServiceImpl.java](../../tj-course/src/main/java/com/tjxt/tjcourse/Service/Impl/CourseDraftServiceImpl.java)、[SeataGrpcClientConfiguration.java](../../tj-course/src/main/java/com/tjxt/tjcourse/Config/SeataGrpcClientConfiguration.java) 和 [SeataGrpcServerConfiguration.java](../../tj-exam/src/main/java/com/tjxt/tjxeam/Config/SeataGrpcServerConfiguration.java)。

交易订单和支付服务也存在跨服务状态变化，但支付回调和订单状态通知主要通过 RabbitMQ 异步处理。AT 只能覆盖同一个同步调用链，不能把已经发出的消息一起回滚。这条链路应先保证消息幂等、状态机和补偿任务，再评估把同步的订单和支付单创建步骤放进全局事务。

订单创建和优惠券核销已经接入 AT。交易服务的 `placeOrder` 开启全局事务，交易服务的 gRPC 客户端拦截器发送 XID，促销服务的服务端拦截器接收 XID。促销库的核销 SQL 同时校验用户、券状态和有效期，券模板的使用数量按实际核销数量递增。订单写入或同步核销任一环节失败时，两个业务库都由 Seata 回滚。

支付回调、退款回调和课表变更继续使用 RabbitMQ。支付单和退款单先按状态条件更新，再发送事件。RabbitMQ 发送失败时，支付服务的 PowerJob 补偿任务会重投终态事件，交易服务和学习服务对重复事件做幂等处理。学习库用 `mq_consume_record` 记录消费事件，并用 `(user_id, course_id)` 唯一键保护课表。消息已经被下游消费后，Seata 无法撤回下游数据库或搜索索引的变化，所以这些链路不放进同一个 AT 事务。

课程浏览量、点赞数、AI 会话和搜索索引不适合接入 AT。它们分别使用 Redis 汇总、RabbitMQ 异步同步、Redis 会话状态和 Elasticsearch 消费更新。把这些高频或异步操作放进全局事务会增加锁持有时间，无法覆盖消息已经投递后的外部状态。

## 验收顺序

1. 检查 `seata`、`tj_course`、`tj_exam`、`tj_trade` 和 `tj_promotion` 中的表是否存在。
2. 启动 Seata Server，确认它已经注册到 Nacos。
3. 确认课程、题库、交易和促销配置使用 `registry.type: nacos`，并且四边都有 `default_tx_group: default`。
4. 启动课程、题库、交易和促销服务，确认日志里没有 Seata 连接失败或事务组找不到的错误。
5. 对课程上架做一次成功测试。
6. 在题库写入成功后人为抛出异常，确认课程库和题库库都恢复到上架前状态。
7. 检查 Seata 控制台和 `seata.global_table`、`seata.branch_table` 的事务状态，确认事务最终提交或回滚。
8. 重复投递同一支付成功事件和退款成功事件，确认交易状态不倒退，课表只新增或删除一次。
9. 让 RabbitMQ 发送返回失败，运行支付或退款补偿任务，确认事件重新投递并在达到十次后停止自动重试。

本地 Docker 验证结果是 Seata 日志出现 `use lock store mode: db`、`use session store mode: db`，并且 Nacos 的 `SEATA_GROUP@@seata-server` 实例健康。若日志出现 `use ... mode: file`，说明没有挂载 `application.yml`，此时不能认为 AT 已经接入数据库。
