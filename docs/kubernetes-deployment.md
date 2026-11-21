# Kubernetes 部署手册

部署默认使用 `tj` 命名空间，运行网关、Java 业务服务、Portal、Admin、小程序 BFF 和中间件。微信小程序本体由微信开发者工具构建和上传。

- [准备环境](#1-准备环境)
- [脚本部署](#2-脚本部署)
- [手动部署](#3-手动部署)
- [访问与验证](#4-访问与验证)
  - [集群内访问](#集群内访问)
  - [从本机访问](#从本机访问)

## 1. 准备环境

云上生产环境通常使用云服务商提供的托管 Kubernetes，例如阿里云 ACK，云厂商维护控制面，团队配置工作节点、网络和存储。[ACK 托管集群](https://www.alibabacloud.com/help/en/ack/ack-managed-and-ack-dedicated/user-guide/ack-cluster-overview/)

### 1.1 安装工具和准备源码

这个项目使用 Linux 容器，本机学习用一个 Linux 节点即可。在 Windows 上本机建集群时，可以选择 Docker Desktop 的 WSL 2 后端，满足 Hyper-V 要求的电脑也可以选择 Hyper-V 后端。WSL 2 是本地运行 Linux 容器的一种选择。若从 Windows 管理已有的 Linux 集群或 ACK 集群，使用 `kubectl`、该集群的 kubeconfig 和到 API Server 的网络连接即可。[Docker Desktop 后端](https://docs.docker.com/desktop/setup/install/windows-install/) · [Kubernetes 集群访问配置](https://kubernetes.io/docs/concepts/configuration/organize-cluster-access-kubeconfig/)

- Windows 选择 **WSL 2 后端**时，确认已开启硬件虚拟化。尚未安装 WSL 时，可以在管理员 PowerShell 里运行 `wsl --install` 并重启，随后安装 Docker Desktop。[安装 WSL](https://learn.microsoft.com/en-us/windows/wsl/install) · [安装 Docker Desktop](https://docs.docker.com/desktop/setup/install/windows-install/)
- 从源码构建并部署时，准备 JDK 25、Maven、OpenSSL、kubectl 和带 Docker Compose v2 的 Docker。执行 `mvn -v` 确认 Maven 使用 JDK 25，再执行 `docker compose version`、`kubectl version --client` 和 `openssl version` 确认工具可用。脚本使用 PowerShell 7.2+（`pwsh`），手动部署示例使用 Bash 和 kind。
- 全量构建默认要求后端、`TJ_Project_Admin`、`TJ_Project_Protal` 和 `TJ_Project_Mp_Api` 位于同一父目录。也可以用 `-AdminProject`、`-PortalProject`、`-MpApiProject` 指定构建目录。

### 1.2 分配 CPU、内存和磁盘

全量启动包含十多个 JVM 和多个存储服务，建议从 **8 vCPU、约 16 GiB 节点内存**起步，同时给宿主机和 Kubernetes 系统组件留出余量。创建集群后用 `kubectl describe nodes` 查看 `Capacity` 和 `Allocatable`，后者是节点实际可分配给 Pod 的资源。

Windows 使用 Docker Desktop 的 WSL 2 后端时，先用 `wsl --status` 查看 WSL 状态，并在 Docker Desktop 的 **Settings → General** 确认使用 WSL 2 引擎。编辑 `%USERPROFILE%\.wslconfig`，已有 `[wsl2]` 段时在该段内修改。宿主机资源充足时可参考下面的分配。这里给 WSL 2 设置 18 GB 内存上限，为节点约 16 GiB 的目标留出系统开销。

~~~ini
[wsl2]
processors=8
memory=18GB
~~~

保存已有 WSL 会话的工作，再执行 `wsl --shutdown` 并重新启动 Docker Desktop，使设置生效。macOS 或 Windows Hyper-V 后端可以在 Docker Desktop 的 **Settings → Resources → Advanced** 分配资源。[WSL 配置](https://learn.microsoft.com/en-us/windows/wsl/wsl-config) · [Docker Desktop 资源设置](https://docs.docker.com/desktop/settings-and-maintenance/settings/)

本项目的基础 PVC 当前共声明 39 GiB。用这个值估算存储，再给容器镜像、构建缓存和运行中的数据留余量。Docker Desktop 用户检查其数据磁盘所在的宿主机分区，可以在 **Settings → Resources → Advanced** 查看或调整磁盘镜像位置。[项目 PVC 清单](../k8s/infra/storage.yaml) · [Docker Desktop WSL 2 数据目录](https://docs.docker.com/desktop/features/wsl/)

### 1.3 创建一个单节点学习集群

下面任选一种。用 Docker Desktop 时，先确认 `docker info --format '{{.OSType}}'` 输出 `linux`。

| 方式 | 如何创建 | kubectl 上下文 |
| --- | --- | --- |
| **Docker Desktop Kubernetes** | 在 Dashboard 的 **Kubernetes** 中选 **Create cluster**，选择 **kind**，节点数设为 **1**。如界面提供 **Show system containers**，可在创建时打开，方便确认脚本导入镜像所用的节点容器。[Docker Desktop Kubernetes](https://docs.docker.com/desktop/use-desktop/kubernetes/) | `docker-desktop` |
| **独立 kind** | 安装 kind 并启动 Docker，执行 `kind create cluster --name tj-learning --wait 5m`。默认创建一个节点，节点使用容器引擎可用的 CPU、内存和磁盘。[kind 快速开始](https://kind.sigs.k8s.io/docs/user/quick-start/) | `kind-tj-learning` |
| **minikube** | 安装 minikube 并启动 Docker，执行 `minikube start -p tj-learning --driver=docker --cpus=8 --memory=16g`。[minikube start](https://minikube.sigs.k8s.io/docs/commands/start/) | `tj-learning` |

在 Windows 上可以直接从 PowerShell 运行 `kind.exe`。它通过 Docker 创建充当 Kubernetes 节点的 Linux 容器。用 Docker Desktop 时，节点容器所在的 Linux 环境由 Docker Desktop 的后端提供，例如 WSL 2 或 Hyper-V。按 Docker Desktop 所选后端准备环境即可。[kind 节点容器](https://kind.sigs.k8s.io/) · [Docker Desktop 后端](https://docs.docker.com/desktop/setup/install/windows-install/)

### 1.4 验证节点、镜像拉取和存储

在 PowerShell 中查询上一步创建的集群。替换 `$kubeContext` 后，下面的命令都使用同一个上下文。

~~~powershell
kubectl config get-contexts
$kubeContext = 'docker-desktop'  # 独立 kind 或 minikube 使用上表中的值
kubectl --context $kubeContext wait --for=condition=Ready node --all --timeout=120s
kubectl --context $kubeContext get nodes -L kubernetes.io/os,kubernetes.io/arch
kubectl --context $kubeContext describe nodes
kubectl --context $kubeContext get storageclass
~~~

应看到一个 `Ready` 的 Linux 节点，且某个 StorageClass 标有 `(default)`。项目的 PVC 省略了 `storageClassName`，会使用这个默认类。如果默认类缺失，先检查集群自带的存储分配器。minikube 可用 `minikube -p tj-learning addons list` 查看 `storage-provisioner` 和 `default-storageclass`，需要时用 `minikube -p tj-learning addons enable <插件名>` 启用。存储类采用 `WaitForFirstConsumer` 时，PVC 会在有 Pod 使用它后才绑定。[minikube 存储](https://minikube.sigs.k8s.io/docs/handbook/persistent_volumes/) · [StorageClass 与卷绑定](https://kubernetes.io/docs/concepts/storage/storage-classes/#volume-binding-mode)

可以在学习集群中用下面的临时 Pod 同时验证两件事。它会拉取项目使用的 `redis:7-alpine` 镜像，并向一个由默认 StorageClass 分配的 `ReadWriteOnce` 卷写入文件。

~~~powershell
@'
apiVersion: v1
kind: PersistentVolumeClaim
metadata:
  name: tj-local-env-check
spec:
  accessModes: [ReadWriteOnce]
  resources:
    requests:
      storage: 128Mi
---
apiVersion: v1
kind: Pod
metadata:
  name: tj-local-env-check
spec:
  restartPolicy: Never
  containers:
    - name: check
      image: redis:7-alpine
      imagePullPolicy: Always
      command: ["sh", "-c", "touch /check/ready && sleep 600"]
      readinessProbe:
        exec:
          command: ["test", "-f", "/check/ready"]
        periodSeconds: 2
      volumeMounts:
        - name: test-volume
          mountPath: /check
  volumes:
    - name: test-volume
      persistentVolumeClaim:
        claimName: tj-local-env-check
'@ | kubectl --context $kubeContext -n default apply -f -

kubectl --context $kubeContext -n default wait --for=condition=Ready pod/tj-local-env-check --timeout=120s
kubectl --context $kubeContext -n default get pod/tj-local-env-check pvc/tj-local-env-check
kubectl --context $kubeContext -n default exec tj-local-env-check -- ls /check/ready
~~~

预期 Pod 就绪、PVC 为 `Bound`、最后一条命令打印 `/check/ready`。如果出现 `ImagePullBackOff`，用 `kubectl --context $kubeContext -n default describe pod tj-local-env-check` 查看节点拉取镜像的错误。如果 PVC 一直 `Pending`，用同样的上下文和命名空间执行 `describe pvc tj-local-env-check`，查看默认 StorageClass 和分配器的事件。检查结束后可以删除这两个测试资源。

~~~powershell
kubectl --context $kubeContext -n default delete pod/tj-local-env-check pvc/tj-local-env-check
~~~

## 2. 脚本部署

~~~powershell
kubectl config get-contexts
./k8s/build-images.ps1
./k8s/generate-security-secrets.ps1
./k8s/deploy.ps1 -Context <context-name> -DemoAccounts
~~~

省略 `-Context` 时使用当前上下文。构建脚本调用 Maven 打包，再通过 Compose 构建镜像。Secret 脚本生成业务数据库密码、字段加密密钥、内部 TLS 证书、两套独立的签名密钥和 BFF 会话密钥。请保留 Git 忽略的本地密钥材料，重复生成会复用它们。

`-DemoAccounts` 供本机端口转发联调用。服务器部署省略该选项，按下文准备自己的管理员账号。[服务器管理员](#服务器管理员)

默认 `-ImageSource Auto` 自动导入本地构建的项目镜像。kind 从 `kind-*` 上下文识别集群名，Docker Desktop 的 kind 节点默认叫 `desktop-control-plane`（可用 `-NodeContainer` 指定），minikube 使用与上下文同名的 profile。节点已具备项目镜像时使用 `-ImageSource Preloaded`。

部署顺序如下。

1. 创建命名空间，应用 Secret、ConfigMap、NetworkPolicy、PVC、数据库和中间件。
2. 执行数据库账户、小程序表、Nacos 配置、Elasticsearch 索引和 PowerJob 应用初始化 Job。脚本会重新执行这些可重复运行的 Job，并等待完成。Canal Adapter 在课程索引建好后就绪。PowerJob 的定时任务仍由使用者在控制台配置。
3. 应用网关、Java、Web 和 BFF 工作负载，等待发布完成。可使用 `-InfrastructureOnly` 只运行前两阶段。

应用就绪后，按本机访问步骤开启端口转发。需要统一 HTTP 入口时，可给部署脚本传入 `-IngressClass`。[端口转发](#从本机访问) · [可选 Ingress](#可选-ingress)

中间件单副本运行，通过 PVC 保存数据。应用声明资源请求、探针和优雅停止。支持 NetworkPolicy 的 CNI 会把跨命名空间的入口限制在四个公开应用的 HTTP 端口。同一命名空间内组件可互访。

用 `kubectl kustomize k8s` 查看默认清单。部署时按基础设施、初始化 Job、应用的顺序执行。

### 使用容器仓库

~~~powershell
$env:TJ_IMAGE_REPOSITORY = 'registry.example.com/tj'
$env:TJ_IMAGE_TAG = 'release-1'
$env:TJ_SEATA_IMAGE_TAG = '2.5.0-mysql-1'
./k8s/build-images.ps1 -ImageRepository $env:TJ_IMAGE_REPOSITORY -ImageTag $env:TJ_IMAGE_TAG -SeataImageTag $env:TJ_SEATA_IMAGE_TAG
docker compose -f docker/docker-compose.yaml config --images | ForEach-Object { docker image push $_; if ($LASTEXITCODE) { throw "Push failed: $_" } }
./k8s/deploy.ps1 -Context <context-name> -ImageSource Registry -ImageRepository $env:TJ_IMAGE_REPOSITORY -ImageTag $env:TJ_IMAGE_TAG -SeataImageTag $env:TJ_SEATA_IMAGE_TAG
~~~

私有仓库需要事先在 `tj` 命名空间配置拉取凭据，例如在默认 ServiceAccount 上引用 `imagePullSecrets`。

## 3. 手动部署

以下命令以 Bash 和本地 kind 集群为例，可在 Linux、WSL 或装有相关工具的 Git Bash 中执行。进入 `TJ_Project_Api` 根目录后逐条运行。整个流程由 Docker、OpenSSL 和 kubectl 直接操作，初始化由 Kubernetes Job 在集群内完成。

### 3.1 确认集群和导入镜像

已有集群时使用它的上下文和名称。只有在尚未创建学习集群时执行 `kind create cluster --name tj-learning`。

~~~bash
kubectl config use-context kind-tj-learning
kubectl get nodes -L kubernetes.io/arch
kubectl get storageclass
kubectl wait --for=condition=Ready node --all --timeout=60s
~~~

确认有默认 StorageClass。下面使用仓库清单的默认镜像标签，导入示例按 `linux/amd64` 节点编写。ARM 节点使用相应的平台构建和导出镜像。

~~~bash
mvn -B -DskipTests package
TJ_IMAGE_REPOSITORY=tj TJ_IMAGE_TAG=dev TJ_SEATA_IMAGE_TAG=2.5.0-mysql \
  docker compose -f docker/docker-compose.yaml build

mkdir -p build
docker image save --platform linux/amd64 -o build/tj-images.tar \
  tj/tj-gateway:dev tj/tj-auth:dev tj/tj-user:dev tj/tj-course:dev \
  tj/tj-data:dev tj/tj-exam:dev tj/tj-learning:dev tj/tj-media:dev \
  tj/tj-message:dev tj/tj-pay:dev tj/tj-trade:dev tj/tj-search:dev \
  tj/tj-remark:dev tj/tj-promotion:dev tj/tj-aigc:dev tj/tj-elasticsearch:dev \
  tj/tj-canal-adapter:dev tj/tj-mp-api:dev tj/tj-admin:dev tj/tj-portal:dev \
  tj/seata-server:2.5.0-mysql
kind load image-archive build/tj-images.tar --name tj-learning
~~~

`docker image save --platform` 需要 Docker API 1.48+。单平台镜像也可用相同镜像列表执行 `kind load docker-image --name tj-learning`。Docker Desktop 的 kind 模式可将同一归档拷到控制平面容器并通过 containerd 导入。使用该集群时先切换到实际上下文，并将 `desktop-control-plane` 替换成实际节点容器名。

~~~bash
MSYS_NO_PATHCONV=1 docker cp build/tj-images.tar desktop-control-plane:/tmp/tj-images.tar
MSYS_NO_PATHCONV=1 docker exec desktop-control-plane ctr -n k8s.io images import /tmp/tj-images.tar
~~~

### 3.2 创建数据库和应用 Secret

仅在首次部署时生成密钥。材料放在 Git 忽略的 `docker/tls/manual/`。更新已有集群时沿用原有 Secret 和证书。换掉字段加密、盲索引密钥或数据库密码会影响现有数据访问。

~~~bash
kubectl apply -f k8s/infra/namespace.yaml
mkdir -p docker/tls/manual
cd docker/tls/manual
umask 077

printf '%s\n' \
  "TJ_AUTH_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_USER_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_COURSE_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_DATA_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_EXAM_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_LEARNING_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_MEDIA_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_MESSAGE_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_PAY_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_TRADE_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_SEARCH_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_REMARK_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_PROMOTION_DB_PASSWORD=$(openssl rand -hex 24)" \
  "TJ_AIGC_DB_PASSWORD=$(openssl rand -hex 24)" > db.env

printf '%s\n' \
  'TJ_FIELD_ENCRYPTION_ENABLED=true' \
  "TJ_FIELD_ENCRYPTION_KEY=$(openssl rand -base64 32)" \
  "TJ_FIELD_BLIND_INDEX_KEY=$(openssl rand -base64 32)" \
  'TJ_TLS_ENABLED=true' \
  'TJ_TLS_CLIENT_AUTH=require' \
  'TJ_HTTP_CLIENT_AUTH=want' \
  'TJ_MTLS_ENABLED=true' \
  'TJ_MTLS_CRL_ENABLED=true' \
  'TJ_TLS_CA=file:/app/keys/internal-ca.crt' \
  'TJ_TLS_CRL=file:/app/keys/internal-ca.crl' > security.env

openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out gateway-jwt-private.pem
openssl pkey -in gateway-jwt-private.pem -pubout -out gateway-jwt-public.pem
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out mp-gateway-jwt-private.pem
openssl pkey -in mp-gateway-jwt-private.pem -pubout -out mp-gateway-jwt-public.pem
printf '%s' "$(openssl rand -hex 48)" > mp-jwt-secret

kubectl -n tj create secret generic tj-db-service-secrets --from-env-file=db.env
kubectl -n tj create secret generic tj-security-secret --from-env-file=security.env
kubectl -n tj create secret generic gateway-signing-key \
  --from-file=private_key.pem=gateway-jwt-private.pem --from-file=public_key.pem=gateway-jwt-public.pem
kubectl -n tj create secret generic mp-gateway-signing-key \
  --from-file=private_key.pem=mp-gateway-jwt-private.pem --from-file=public_key.pem=mp-gateway-jwt-public.pem
kubectl -n tj create secret generic mp-api-secret --from-file=JWT_SECRET=mp-jwt-secret
~~~

`tj-runtime-secret` 由基础设施清单创建，包含学习环境使用的 Nacos、MySQL 等账号配置。

### 3.3 为内部服务签发证书

仍在 `docker/tls/manual/` 中，将下面内容保存成 `ca.cnf`。每个 Java 服务用自己的证书，证书名称与 Kubernetes Service 的 DNS 名一致。证书同时含有服务端和客户端用途。

~~~ini
[ ca ]
default_ca = internal_ca

[ internal_ca ]
certificate = internal-ca.crt
private_key = internal-ca.key
database = index.txt
new_certs_dir = issued
serial = serial
crlnumber = crlnumber
default_md = sha256
default_days = 90
default_crl_days = 30
policy = service_identity
copy_extensions = copy
x509_extensions = service_cert
crl_extensions = crl_ext

[ service_identity ]
commonName = supplied

[ service_cert ]
basicConstraints = critical,CA:FALSE
keyUsage = critical,digitalSignature
extendedKeyUsage = serverAuth,clientAuth
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid,issuer

[ crl_ext ]
authorityKeyIdentifier = keyid:always
~~~

首次生成内部 CA。Git Bash 下给 `openssl req` 加的 `MSYS_NO_PATHCONV=1` 用于保留 `/CN=...` 的原样参数。

~~~bash
mkdir -p issued
touch index.txt
printf '1000\n' > serial
printf '1000\n' > crlnumber

openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out internal-ca.key
MSYS_NO_PATHCONV=1 openssl req -new -x509 -key internal-ca.key -sha256 -days 3650 \
  -subj '/CN=tjxt-internal-ca' -out internal-ca.crt \
  -addext 'basicConstraints=critical,CA:TRUE' \
  -addext 'keyUsage=critical,keyCertSign,cRLSign' \
  -addext 'subjectKeyIdentifier=hash'
openssl ca -config ca.cnf -gencrl -out internal-ca.crl
~~~

逐个将 `service` 改成对应服务名并执行下面这组命令。完整清单为 `gateway-service`、`auth-service`、`user-service`、`course-service`、`data-service`、`exam-service`、`learning-service`、`media-service`、`message-service`、`pay-service`、`trade-service`、`search-service`、`remark-service`、`promotion-service`、`aigc-service`。支付默认 0 副本，预先创建它的证书便于后续启用。

~~~bash
service=auth-service
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "${service}.key"
MSYS_NO_PATHCONV=1 openssl req -new -key "${service}.key" -out "${service}.csr" \
  -subj "/CN=${service}" \
  -addext "subjectAltName=DNS:${service},DNS:${service}.tj.svc,DNS:${service}.tj.svc.cluster.local"
openssl ca -config ca.cnf -batch -notext -in "${service}.csr" -out "${service}.crt"

openssl verify -CAfile internal-ca.crt -CRLfile internal-ca.crl -crl_check \
  -purpose sslserver -verify_hostname "$service" "${service}.crt"
openssl verify -CAfile internal-ca.crt -purpose sslclient "${service}.crt"

kubectl -n tj create secret generic "tj-tls-${service}" \
  --from-file=internal-ca.crt --from-file=internal-ca.crl \
  --from-file="${service}.crt" --from-file="${service}.key"
~~~

CA 私钥留在本地。集群中的 TLS Secret 只含 CA 证书、CRL 和单个服务的证书及私钥。CRL 有效期为 30 天，到期前用同一个 CA 生成新 CRL，并同步到各服务的 TLS Secret。服务证书默认 90 天，到期前重签。

### 3.4 依次应用基础设施、初始化和应用清单

回到后端仓库根目录。仓库已包含生成好的 ConfigMap 和应用清单，可直接使用。发布 Nacos 配置时使用 `k8s/infra` 中的 ConfigMap，其中的网关路由使用与证书匹配的 Service DNS。

~~~bash
cd ../../..
kubectl apply -k k8s/infra
kubectl -n tj rollout status statefulset/tj-mysql statefulset/powerjob-mysql \
  deployment/tj-nacos deployment/tj-elasticsearch --timeout=15m

kubectl apply -k k8s/init
kubectl -n tj wait --for=condition=complete --timeout=15m \
  job/tj-db-service-users-init job/tj-mp-db-init job/tj-nacos-config-init \
  job/tj-elasticsearch-init job/tj-powerjob-apps-init
kubectl -n tj rollout status deployment/tj-canal-adapter --timeout=15m

kubectl apply -k k8s/apps
kubectl -n tj rollout status deployment -l app.kubernetes.io/part-of=tj --timeout=15m
kubectl -n tj get pods,svc,pvc,jobs
~~~

等待 Job 全部完成后再发布应用。修改了初始化内容并需要重跑时，可执行 `kubectl delete -k k8s/init --ignore-not-found`，再执行 `kubectl apply -k k8s/init` 和上面的等待命令。此过程保留数据库和 PVC。

仅用于本机学习时，可以将上面的 `kubectl apply -k k8s/apps` 换成 `kubectl apply -k k8s/local-apps`，在账号库为空时创建演示账号。确认集群里没有已生效的公开入口，再应用演示覆盖层。

手动部署完成后，使用同一套端口转发命令。集群已有 Ingress 控制器时，也可直接用 `kubectl` 应用 Ingress 清单。[端口转发](#从本机访问) · [可选 Ingress](#可选-ingress)

升级已有集群的小程序 BFF 时，重新构建并导入该镜像，使用新的镜像标签触发滚动更新。复用 `dev` 配合 `IfNotPresent` 时，节点可能继续运行本地缓存的旧镜像。

## 4. 访问与验证

### 集群内访问

在 `tj` 命名空间内，Pod 可用下面的 Service 短名访问，例如 `http://gateway-service:10010`。从别的命名空间解析时，可用 `gateway-service.tj.svc.cluster.local`，集群域名以实际配置为准。支持 NetworkPolicy 的集群按仓库规则仅跨命名空间开放网关、Portal、Admin 和小程序 BFF 的 HTTP 端口。

Portal 和 Admin 的 API 请求由浏览器发起。镜像构建参数 `TJ_API_HOST` 会写入前端的 `VITE_API_HOST`，应填写浏览器能访问的网关地址。小程序 BFF 从集群内调用网关，使用 `http://gateway-service:10010`。

#### 应用

通过网关调用业务接口时，使用网关地址加对应前缀。例如课程分类接口是 `http://gateway-service:10010/course/v2/categorys/getAllOfOneLevel`，网关转发时会移除 `/course`。直连 Java 业务服务使用下表的内部 HTTPS 或 gRPC 端口，沿用内部 CA、双向 TLS 和服务身份配置。Spring gRPC 的目标地址示例为 `static://course-service:11013`。

| 服务 | Web 地址 | gRPC 地址 | 网关前缀 |
| --- | --- | --- | --- |
| 网关 | `http://gateway-service:10010` | — | — |
| 认证 | `https://auth-service:10011` | `auth-service:11011` | `/auth` |
| 用户 | `https://user-service:10012` | `user-service:11012` | `/user` |
| 课程 | `https://course-service:10013` | `course-service:11013` | `/course` |
| 数据 | `https://data-service:10014` | `data-service:11014` | `/data` |
| 考试 | `https://exam-service:10015` | `exam-service:11015` | `/exam` |
| 学习 | `https://learning-service:10016` | `learning-service:11016` | `/learning` |
| 媒资 | `https://media-service:10017` | `media-service:11017` | `/media` |
| 消息 | `https://message-service:10018` | `message-service:11018` | `/message` |
| 支付 | `https://pay-service:10019` | `pay-service:11019` | `/pay` |
| 交易 | `https://trade-service:10020` | `trade-service:11020` | `/trade`、`/order` |
| 搜索 | `https://search-service:10021` | `search-service:11021` | `/search` |
| 评价与收藏 | `https://remark-service:10022` | `remark-service:11022` | `/remark` |
| 营销 | `https://promotion-service:10023` | `promotion-service:11023` | `/promotion` |
| 学习助手 | `https://aigc-service:10024` | `aigc-service:11024` | `/aigc` |
| 小程序 BFF | `http://tj-mp-api:8080` | — | — |
| 学生端 Portal | `http://tj-portal:80` | — | — |
| 管理端 Admin | `http://tj-admin:80` | — | — |

支付默认为 0 副本，配置并启用支付后才会有可用端点。

#### 基础设施

| 服务 | 集群内地址与协议 |
| --- | --- |
| MySQL | `tj-mysql:3306`（MySQL） |
| PowerJob 数据库 | `powerjob-mysql:3306`（MySQL） |
| Java 服务 Redis | `tj-redis:6379`（Redis） |
| 小程序 Redis | `tj-mp-redis:6379`（Redis） |
| Nacos | `http://tj-nacos:8848`（服务客户端/API）、`http://tj-nacos:8849`（控制台）、`tj-nacos:9848`（客户端 gRPC）、`tj-nacos:9849`（服务端 gRPC） |
| RabbitMQ | `tj-rabbitmq:5672`（AMQP）、`http://tj-rabbitmq:15672`（管理界面） |
| Elasticsearch | `http://tj-elasticsearch:9200`（REST）、`tj-elasticsearch:9300`（节点传输） |
| Canal | `tj-canal:11111`（Canal 客户端协议） |
| Canal Adapter | `http://tj-canal-adapter:8080`（HTTP） |
| Seata | `tj-seata-server:8091`（事务协调）、`http://tj-seata-server:7091`（控制台） |
| PowerJob | `http://tj-powerjob:7700`（HTTP） |
| Sentinel | `http://tj-sentinel:8858`（控制台） |

#### 可选观测服务

启用观测清单后，以下地址也在 `tj` 命名空间内使用。

| 服务 | 集群内地址与协议 |
| --- | --- |
| SkyWalking OAP | `tj-skywalking-oap:11800`（gRPC）、`http://tj-skywalking-oap:12800`（HTTP） |
| SkyWalking UI | `http://tj-skywalking-ui:8080` |
| Graylog | `http://tj-graylog:9000`（Web）、`tj-graylog:12201`（GELF UDP）、`tj-graylog:1514`（Syslog UDP） |
| Graylog MongoDB | `tj-graylog-mongodb:27017`（MongoDB） |
| Graylog OpenSearch | `http://tj-graylog-opensearch:9200` |

可用以下命令查看 Service 和就绪端点，再从小程序 Redis 的 Pod 检查内部 DNS 与端口是否可达。

~~~bash
kubectl -n tj get svc
kubectl -n tj get endpointslice -l kubernetes.io/service-name=course-service
kubectl -n tj exec deployment/tj-mp-redis -- redis-cli -h tj-redis -p 6379 PING
~~~

### 从本机访问

两种方式默认都创建集群内的 `ClusterIP` Service。本机入口通过下列端口转发命令单独开启。确保 `kubectl` 的上下文与部署时一致，分别在四个终端运行并保持终端打开。

~~~bash
kubectl -n tj port-forward svc/gateway-service 10010:10010
kubectl -n tj port-forward svc/tj-portal 8081:80
kubectl -n tj port-forward svc/tj-admin 8082:80
kubectl -n tj port-forward svc/tj-mp-api 8080:8080
~~~

| 服务 | 本机入口 | Service 端口 |
| --- | --- | --- |
| 网关 | `http://localhost:10010` | `10010` |
| 学生端 Portal | `http://localhost:8081` | `80` |
| 管理端 Admin | `http://localhost:8082` | `80` |
| 小程序 BFF | `http://localhost:8080` | `8080` |

默认前端镜像使用 `http://localhost:10010` 访问网关。端口转发的格式是 `本机端口:Service 端口`，默认监听本机回环地址。其他 TCP 服务也可按集群内地址表选取 Service 名和端口，例如用 `kubectl -n tj port-forward svc/tj-nacos 8849:8849` 打开 Nacos 控制台。

可以通过以下命令验证本机入口。

~~~powershell
kubectl -n tj get pods,svc,pvc,jobs
Invoke-RestMethod http://localhost:10010/auth/v2/jwks
Invoke-RestMethod http://localhost:8080/health/ready
~~~

五个初始化 Job 应为 Complete，核心 Pod 应 Ready，PVC 应为 Bound。可访问 BFF 的 `/api/course/categories/tree` 和 `/api/course/list?pageNo=1&pageSize=1` 验证 MySQL 分类数据与 Elasticsearch 搜索链路。用 Portal 或 Admin 验证登录和刷新，再按需验收 gRPC、RabbitMQ、Seata、Canal 和 PowerJob。

### 服务器管理员

基础应用清单默认关闭演示管理员和演示学员初始化。全新数据库需要先在 `tj` 命名空间创建 `tj-bootstrap-admin` Secret。把下面两个键放进工作区外的私有文件，用自己可用的手机号和至少 16 字符的随机密码替换示例值。

~~~dotenv
TJ_USER_BOOTSTRAP_ADMIN_PHONE=<管理员手机号>
TJ_USER_BOOTSTRAP_ADMIN_PASSWORD=<随机密码>
~~~

~~~bash
kubectl apply -f k8s/infra/namespace.yaml
kubectl -n tj create secret generic tj-bootstrap-admin --from-env-file=/path/to/private-admin.env
~~~

用 `k8s/apps` 部署后，用户服务在员工账号为空时创建首个管理员，可用上面的手机号登录。确认登录成功后，删除一次性的初始化 Secret 并重启用户服务，使密码退出容器环境。已有的管理员和密码会保留。

~~~bash
kubectl -n tj delete secret tj-bootstrap-admin
kubectl -n tj rollout restart deployment/user-service
~~~

从演示集群往服务器迁移时，通过本机端口转发登录管理端，在「个人中心」修改演示管理员密码。改密会撤销该账号的既有会话。随后应用 `k8s/apps`，确认新密码可登录后再启用公网入口。服务器模式下，用户服务会拒绝首个管理员的演示密码。迁移了演示学员数据时，也应改密或停用该演示学员。

### 可选 Ingress

服务器部署可以用 Ingress 提供稳定的 HTTP/HTTPS 入口。入口配置在 `k8s/apps/ingress.yaml`，默认以注释形式留在应用的 Kustomize 资源列表中。准备好管理员、控制器、域名和 TLS 后，取消 `# - ingress.yaml` 这一行的注释，即可随 `kubectl apply -k k8s/apps` 应用。[服务器管理员](#服务器管理员) · [Ingress 清单](../k8s/apps/ingress.yaml)

| 方式 | 访问入口 | 生效条件 |
| --- | --- | --- |
| 服务器 Ingress | 客户端通过 DNS 和控制器的 80/443 端口访问，例如 `https://portal.example.com` | 控制器、DNS 和路由都就绪即可持续访问。HTTPS 使用 `tj` 命名空间内的证书 Secret |
| 本机 `kubectl port-forward` | 执行 `kubectl` 的机器通过回环地址访问，例如 `http://localhost:8081` | 转发进程运行期间有效，适合本机调试 |

集群已有控制器时，用 `kubectl get ingressclass` 确认类名。脚本部署可按下方示例使用站点地址重新构建。

~~~powershell
./k8s/build-images.ps1 -ApiHost http://api.localhost -PortalSiteUrl http://portal.localhost -ImageTag ingress-v1
./k8s/deploy.ps1 -IngressClass <class-name> -ImageTag ingress-v1
~~~

手动部署时，在 Bash 中执行 `export TJ_API_HOST=http://api.localhost TJ_PORTAL_SITE_URL=http://portal.localhost`，再按第 3 节构建并导入镜像。把清单中的 `ingressClassName` 填成实际类名，待应用就绪后执行 `kubectl -n tj apply -f k8s/apps/ingress.yaml`。[Ingress 清单](../k8s/apps/ingress.yaml)

入口是 `portal.localhost`、`admin.localhost`、`api.localhost` 与 `mp-api.localhost`，主机名需解析到控制器入口。用非 80 端口转发控制器时，前端构建参数也需包含该端口。上传和 SSE 路由需按所选控制器配置请求大小、超时和流式代理。真实域名可在 [Ingress 清单](../k8s/apps/ingress.yaml) 配置 host 与 TLS，并用相应 HTTPS 地址重新构建前端。

从旧清单升级时，执行 `kubectl -n tj delete ingress tj-management --ignore-not-found` 移除旧管理入口。停用公开路由时，可删除 `tj-public` Ingress。

### 可选观测与支付

- 脚本部署可加 `-Observability`，手动部署可执行 `kubectl apply -k k8s/observability`，启用 SkyWalking OAP/UI、Graylog、MongoDB 和 OpenSearch。管理界面可按对应的 Service 端口开启本机转发。
- `pay-service` 默认 0 副本。创建 `tj-pay-secret`，包含 `ALIPAY_APP_ID`、`ALIPAY_MERCHANT_PRIVATE_KEY`、`ALIPAY_PUBLIC_KEY`，再执行 `kubectl -n tj scale deployment/pay-service --replicas=1`。长期启用时，在本地 Kustomize 配置中维护副本数，避免被默认清单调回 0。
- AIGC、微信登录、短信与支付回调需要提供方凭据。AIGC 凭据通过 `tj-aigc-secret` 注入。中间件预置了学习环境账号，请在本机或可信网络访问。

## 5. 更新、诊断与数据

发布时给镜像使用新的 `-ImageTag` 并以相同标签部署。复用标签时，Kubernetes 会保留现有 Pod。网关回滚示例：

~~~powershell
kubectl -n tj rollout history deployment/gateway-service
kubectl -n tj rollout undo deployment/gateway-service
kubectl -n tj rollout status deployment/gateway-service
~~~

诊断初始化和运行问题：

~~~powershell
kubectl -n tj get events --sort-by=.lastTimestamp
kubectl -n tj logs job/tj-nacos-config-init
kubectl -n tj logs job/tj-elasticsearch-init
kubectl -n tj describe pod <pod-name>
kubectl -n tj logs deployment/gateway-service --tail=100
~~~

| 现象 | 检查 |
| --- | --- |
| PVC Pending | 默认 StorageClass、存储容量、PVC 事件 |
| ImagePullBackOff | 节点镜像、镜像标签、仓库可达性和凭据 |
| Java Pod 无法启动 | Secret、Nacos Job、数据库账户 Job、容器日志 |
| 页面能打开但请求失败 | 浏览器访问的 API 地址和前端构建参数 |
| 更新 Secret 后仍使用旧配置 | 确认新 Secret 已应用，滚动重启依赖它的 Deployment |

已有数据迁移时，先备份原数据库，用新集群验证 PVC 和初始化，再选定停写窗口导入备份。

会话协议升级时一并更新 auth、gateway、user、Admin、Portal 和小程序 BFF。
`k8s/generate-security-secrets.ps1` 生成独立的 `mp-gateway-signing-key`，只有 BFF 挂载委托私钥，网关挂载委托公钥。
旧版 Portal 会话缺少服务端会话 ID，升级后需要重新登录。小程序用仍有效的刷新凭证换取包含会话 ID 的 Access Token。
外部 HTTPS 部署应给 auth 配置 `TJ_AUTH_COOKIE_SECURE=true`，并按 Web 站点的 Origin 配置网关的 `TJ_WEB_ALLOWED_ORIGINS`。

执行 `kubectl delete -k k8s/apps` 可停止应用并保留基础设施和 PVC。删除 `tj` 命名空间会删除 PVC，底层卷是否保留取决于存储类的回收策略。
