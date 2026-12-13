# Kubernetes 开发环境

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：本机启动开发环境、网关转发与镜像构建后更新集群的快速流程。

按 [Kubernetes 部署手册](kubernetes.md) 启动环境。开发页面或 API 客户端时，可将网关转发到 `http://localhost:10010`，让前端开发服务器使用相同地址。

开发 Java 服务时可先运行 Maven 测试，再构建指定镜像。以搜索服务为例：

~~~powershell
mvn -B -pl tj-search -am test
mvn -B -pl tj-search -am -DskipTests package
docker compose -f docker/docker-compose.yaml build tj-search
~~~

给镜像指定新标签并导入节点后，可用 `kubectl set image` 更新对应 Deployment。诊断示例：

~~~powershell
kubectl -n tj get deploy,sts,job,svc,pvc
kubectl -n tj logs deploy/search-service -f
kubectl -n tj logs job/tj-elasticsearch-init
kubectl -n tj port-forward svc/tj-elasticsearch 9200:9200
~~~

在 IDE 调试时通过端口转发访问中间件，并覆盖应用配置中的对应地址。依赖 Service DNS 或 Nacos 注册的集成验证在集群内运行。
