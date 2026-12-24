# 开发约定

> **状态**：现行
> **最后核对**：2026-12-24
> **适用**：`docs/guides/` 的文档索引、状态标注与维护约定。

`docs/guides/` 给的是“写代码时怎么落地”的约定：Lombok 注解怎么选、Spring 注解读到时怎么理解、函数式写法用到什么程度，以及 JavaDoc、TypeScript 注释和 Markdown 文档怎么写。规则只描述仓库当前做法，示例都指向真实代码入口，不替代框架官方文档；架构层面的约束见 `../architecture/`。

## 文档索引

| 文档 | 内容 | 状态 | 最后核对 |
| --- | --- | --- | --- |
| [lombok-conventions.md](lombok-conventions.md) | 实体 / DTO 的 Lombok 注解组合、常见坑与提交前检查 | 现行 | 2026-12-13 |
| [spring-annotations.md](spring-annotations.md) | 按场景速查 Spring Boot、Framework、Security、MQ、gRPC 与 JSpecify 注解，了解[全局自动配置如何登记](spring-annotations.md#全局自动配置如何登记) | 现行 | 2026-12-24 |
| [functional-programming.md](functional-programming.md) | 纯函数边界：哪些校验 / 转换该抽、哪些位置保持原样 | 现行 | 2026-12-13 |
| [documentation.md](documentation.md) | JavaDoc、TypeScript 注释、Markdown 文档规范与状态头约定 | 现行 | 2026-12-13 |
| [testing-and-mock.md](testing-and-mock.md) | 全仓测试分层、后端 Mock 范式与踩坑、测试套件清单与执行命令 | 现行 | 2026-12-14 |
| [layering-and-models.md](layering-and-models.md) | PO / DAO / BO / DTO / VO 在本项目的落点（BO 无独立类、职责在 Service）与「新代码放哪」 | 现行 | 2026-12-18 |
| [transactions-and-idempotency.md](transactions-and-idempotency.md) | 什么业务要事务、回滚、手动事务（TransactionTemplate）与幂等：判据、项目实例与速查数字 | 现行 | 2026-12-18 |

## 维护约定

### 状态图例

| 状态 | 含义 | 使用方式 |
| --- | --- | --- |
| 现行 | 与当前代码、依赖版本和写法一致 | 可直接照做 |
| 部分过时 | 主体结论仍成立，但有个别小节或示例待补、待复核 | 按状态行注明的小节核对后再引用 |
| 历史记录 | 只说明当时怎么做的 | 仅用于追溯，不要据此施工 |
| 预留 | 占位或方案已存在但未纳入当前主链路 | 启用前重新验证，不能默认已生效 |

### 更新规则

1. Spring Boot / Lombok / JSpecify 等依赖版本升级或注解用法变化时，更新 `lombok-conventions.md` 与 `spring-annotations.md`。
2. 新增公共工具类、纯函数或校验入口时，把真实入口补进 `functional-programming.md`，并确认过滤器、拦截器、Service 编排的边界未被改写。
3. 文档写法、状态头或注释规范调整时，先改 `documentation.md`，再回头批量核对本目录各文档。
4. 每次核对后更新“最后核对”日期，并同步 H1 状态头和本表；新增文档时在本表补一行并写清状态。
5. 文件移动或改名时先修完相对链接（`../` 层级随目录变化），失效链接要么修到实际文件，要么删链接留文字。

### 相关目录

| 入口 | 内容 |
| --- | --- |
| [架构总览](../architecture/overview.md) | 模块划分、请求链路与全局约定 |
| [数据库](../data/database.md) | 库表职责、迁移与排序规则 |
| [MQ 绑定](../data/mq.md) | 交换机 / 队列绑定、消费幂等与死信 |
| [安全实现](../security/spring-security-impl.md) | Spring Security 配置与过滤器链 |
| [运维手册](../operations/README.md) | 日志、排障与审计记录 |
| [docs 索引](../README.md) | 全部文档目录 |
