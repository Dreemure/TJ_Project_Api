# Seata 使用说明

## 这套部署里各组件的职责

Seata Server 是一个独立的 Spring Boot 应用。它负责协调全局事务，业务服务负责执行自己的本地数据库事务。

Nacos 在这套部署里承担 Seata 的服务注册和发现。Seata Server 启动后把自己的服务实例注册到 Nacos，课程服务和题库服务根据 `default_tx_group` 找到对应的 Seata 集群，再连接 Seata 的 `8091` 端口。

接入 Nacos 是当前项目采用服务发现方案的原因。它支持 Seata 地址变化、多副本 TC 和故障转移。Seata 也支持 `registry.type: file` 加固定 `grouplist`，这种方式适合单节点本地调试，但不会使用 Nacos 的服务发现能力。

## Seata 如何连接 MySQL

Seata Server 连接 `seata` 数据库，保存全局事务、分支事务和全局锁。配置位于 [docker/seata/application.yml](../docker/seata/application.yml) 的 `seata.store.db`。

课程服务连接 `tj_course`，题库服务连接 `tj_exam`，交易服务连接 `tj_trade`，促销服务连接 `tj_promotion`。每个参与 AT 事务的业务库都要有自己的 `undo_log` 表。Seata 数据源代理会在业务库的本地事务中保存回滚信息，回滚时由对应业务服务读取本库的 `undo_log` 恢复数据。

初始化脚本已经创建 `seata` 库、Seata 的四张协调表，以及课程库、题库、交易库和促销库的 `undo_log`。新环境启动时由 MySQL 初始化脚本执行。已有数据卷需要单独检查缺失的表。

## 当前配置

Docker 和 Kubernetes 都把 [docker/seata/application.yml](../docker/seata/application.yml) 挂载到 Seata 2.5 镜像的 `resources` 目录。这是运行时唯一的配置来源，避免同时维护 `registry.conf`、`file.conf` 和 Spring Boot 配置导致实际生效值不一致。项目镜像由 [docker/seata/Dockerfile](../docker/seata/Dockerfile) 在 `/lib/jdbc` 放入 MySQL 驱动，否则 Seata 的数据库存储模式无法启动。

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

课程上架入口已经使用 `@GlobalTransactional`。课程服务的 gRPC 客户端拦截器负责发送 XID，题库服务的 gRPC 服务端拦截器负责接收并绑定 XID，两个数据源都启用了 AT 代理。原来放在 `copySubject2Draft()` 上的注解已经移除，因为它只覆盖下架时的一段逻辑，而且同一个类中的直接调用无法经过 Spring 代理。相关代码见 [CourseDraftServiceImpl.java](../tj-course/src/main/java/com/tjxt/tjcourse/Service/Impl/CourseDraftServiceImpl.java)、[SeataGrpcClientConfiguration.java](../tj-course/src/main/java/com/tjxt/tjcourse/Config/SeataGrpcClientConfiguration.java) 和 [SeataGrpcServerConfiguration.java](../tj-exam/src/main/java/com/tjxt/tjxeam/Config/SeataGrpcServerConfiguration.java)。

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
