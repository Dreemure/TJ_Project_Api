# Kubernetes 学习练习

完成 [部署](kubernetes-deployment.md) 后，可以在单节点集群上做以下练习：

1. 用 `kubectl -n tj get deploy,sts,pvc` 对照工作负载类型和存储卷。
2. 删除一个 Portal Pod，观察 Deployment 创建替代 Pod 和 Service 恢复可用端点。
3. 用新标签更新网关镜像，查看 `kubectl rollout history`，再回滚并验证 JWKS。
4. 在独立测试环境验证 MySQL 备份和恢复，记录存储类与回收策略。
5. 按需启用观测层，查看应用日志、链路和节点的资源占用。
