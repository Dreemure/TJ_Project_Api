# 媒资模块说明（tj-media：阿里云 OSS V2 + VOD V2）

> **状态**：部分过时
> **最后核对**：2026-12-13
> **适用**：`tj-media` 的 OSS V2 / VOD V2 媒资存储、播放地址契约与 MNS 事件通知；§5 配置示例的默认值与 `docker/nacos/media-service.yaml` 已有出入。

> 项目：`TJ_Project_Api`（Spring Boot 4.1.3 + Spring Cloud 2025.1.3 + Java 25）
> 方言：`media-service`，HTTP `10017` / gRPC `11017`，库 `tj_media`，包 `com.tjxt.tjmedia`
> 本文说明"文件与视频怎么存、播放地址怎么给前端、配置写在哪里"。

---

## 1. 云能力分工

| 能力               | 用的云产品 | SDK                                                 | 用途                                         |
| ------------------ | ---------- | --------------------------------------------------- | -------------------------------------------- |
| 普通文件（图片等） | OSS        | `com.aliyun:alibabacloud-oss-v2`                    | 上传 / 下载 / 删除                           |
| 视频媒资           | VOD        | `com.aliyun:alibabacloud-vod20170321`（异步客户端） | 申请上传凭证、查媒资、查播放地址、删除       |
| 视频实际上传       | OSS        | `com.aliyun:alibabacloud-oss-v2`                    | 拿 VOD 返回的临时凭证直传点播存储桶          |
| 转码完成通知       | MNS        | `com.aliyun.mns:aliyun-sdk-mns`                     | 消费点播事件通知，回写媒资状态/封面/播放地址 |

**点播 / OSS 全链路只用 V2 版 SDK**，不含 `aliyun-sdk-oss`(V1) / `aliyun-java-sdk-vod`(V1) / 任何腾讯云依赖。
唯一的 V1 依赖是 MNS（`com.aliyun.mns:aliyun-sdk-mns`）——MNS 官方没有 V2 版 Java SDK。

> 播放器 SDK（Aliplayer）**与本模块无关**。播放器 SDK 是纯前端的 JS/CSS 包，
> 后端不引用、也不需要为它做任何适配。

---

## 2. ⚠️ 播放地址契约（前端对接必读）

### 2.1 接口

```
GET /medias/signature/play?sectionId={小节id}    前台播放（会判断是否购买/是否免费试看）
GET /medias/signature/preview?mediaId={媒资id}   管理端预览
```

### 2.2 返回体

```json
{
  "fileId": "9f4a1c2b3d4e5f60718293a4b5c6d7e8",
  "signature": "auth_key=1730000000-123456-0-0e9048c8c7de46b6015618f42de7f1a2",
  "mediaUrl": "http://example.aliyundoc.com/test/bee21427ca33-19bd8528d1d5.mp4?auth_key=1730000000-123456-0-0e9048c8c7de46b6015618f42de7f1a2"
}
```

### 2.3 前端怎么用（**只有一个字段要吃**）

**直接使用 `mediaUrl`，它就是可直接播放的完整地址**，不要再自己拼签名：

```js
const { mediaUrl } = res.data

// 方案 A：原生 <video>（零成本）
videoEl.src = mediaUrl

// 方案 B：Aliplayer（Web 标准版 License 免费，需在控制台申请绑定）
player = new Aliplayer({ source: mediaUrl /* ... */ })
```

| 字段        | 说明                                  | 前端是否需要             |
| ----------- | ------------------------------------- | ------------------------ |
| `mediaUrl`  | **完整可播放地址**（已带鉴权参数）    | ✅ 用它                  |
| `signature` | 单独的鉴权串，形如 `auth_key=xxx`     | 仅在"自行拼接地址"时需要 |
| `fileId`    | 视频在点播的唯一标识（32 位十六进制） | 一般不需要               |

### 2.4 与迁移前的差异（**注意：不是原样返回**）

|                  | 迁移前（腾讯云）                                  | 现在（阿里云）                                           |
| ---------------- | ------------------------------------------------- | -------------------------------------------------------- |
| 返回字段         | `fileId` + `signature`                            | `fileId` + `signature` + **`mediaUrl`**                  |
| `fileId` 格式    | 数字串，如 `387702302659783576`                   | 32 位十六进制，如 `9f4a1c2b...`                          |
| `signature` 含义 | 腾讯云 JWT `psign`                                | 阿里云 URL 鉴权 `auth_key=时间戳-随机数-uid-md5`         |
| 播放地址         | 前端从 `fileId` 自行构造 / 播放器内部构造         | 后端直接下发完整 `mediaUrl`                              |
| 播放器           | 腾讯云 `TCPlayer`（`appID` + `fileID` + `psign`） | 任意能播 HTTP 地址的播放器（原生 `<video>` / Aliplayer） |

> **`psign` 与 `auth_key` 互不兼容**，`fileId` 格式也不同 —— 前端的腾讯云播放器调用
> （`new TCPlayer({appID, fileID, psign})`）必须改造，无法沿用。

### 2.5 `auth_key` 是什么

阿里云 URL 鉴权（方式 A），由 **CDN 层**校验，与播放器 SDK 无关：

```
播放地址?auth_key=timestamp-rand-uid-md5hash
md5hash = MD5(URI-timestamp-rand-uid-PrivateKey)
```

试看地址额外规则（来自[试看文档](https://help.aliyun.com/zh/vod/use-cases/configure-the-preview-feature)）：

```
md5hash = MD5(URI-timestamp-rand-uid-PrivateKey-previewTime)
地址末尾追加 &end=<试看时长，秒>
```

- `URI` 必须是**点播返回的真实播放路径**（转码后的文件名），不是本地拼的路径
- `PrivateKey` 即 `tj.ali.vod.url-key`（控制台 URL 鉴权的主 Key）

---

## 3. 上传流程

```
管理端上传视频
  │
  ├─1. VOD CreateUploadVideo        申请上传凭证，返回 VideoId + Base64(UploadAddress/UploadAuth)
  ├─2. 解析 UploadAddress           Endpoint / Bucket / FileName
  ├─3. 解析 UploadAuth              AccessKeyId / AccessKeySecret / SecurityToken
  ├─4. OSS V2 PutObject             用临时凭证直传点播存储桶（⚠️ 必须 SignerV1）
  └─5. 回查媒资信息                  返回 fileId / mediaUrl / coverUrl
        │
前端拿到 fileId ──► POST /medias  保存媒资到库
```

**必须注意的点**：

1. **点播存储桶只支持 V1 签名**，上传时必须显式指定 `SignerV1`，否则一定 403
2. VOD V2 只有**异步客户端**，服务端在业务线程上用带超时的 `get()` 等待结果
3. `DeleteVideo` 的 `VideoIds` **单次最多 20 个**，`deleteFiles` 已按 20 分批

---

## 4. 关键实现位置

| 类                                   | 职责                                                     |
| ------------------------------------ | -------------------------------------------------------- |
| `Storage/Ali/AliMediaStorage.java`   | `IMediaStorage` 的阿里云实现：上传凭证、签名、查询、删除 |
| `Storage/Ali/AliFileStorage.java`    | `IFileStorage` 的 OSS V2 实现：普通文件上传/下载/删除    |
| `Utils/PlayUrlUtils.java`            | 播放地址纯函数：拼完整地址、剥过期鉴权参数、取鉴权路径   |
| `Config/AliConfig.java`              | OSS V2 / VOD V2 客户端与存储实现装配                     |
| `Config/AliProperties.java`          | `tj.ali.*` 配置绑定（含 `tj.ali.mns.*`）                 |
| `Task/VodEventNotifyTask.java`       | 消费 MNS 里的点播事件通知，转码完成后回写媒资信息        |
| `Service/Impl/MediaServiceImpl.java` | 组装 `VideoPlayVO`（签名 + 完整地址）                    |

### 4.1 两条设计约定

- **入库地址不带签名**：`media_url` 落库前会剥掉 `auth_key`。签名会过期，
  把带签名的地址存库等于存了一个定时炸弹。
- **一次播放请求最多回查点播一次**：`AliMediaStorage` 缓存"videoId → 完整播放地址"，
  签名取 URI 与下发基础地址复用同一份缓存。

---

## 5. 配置（Nacos `media-service.yaml`）

```yaml
tj:
  platform:
    file: ALI
    media: ALI
  media: # 事件通知消费任务的调度参数（可选）
    event:
      interval: 1s
      initial-delay: 30s
  ali:
    access-id: ${ALIYUN_ACCESS_KEY_ID:}
    access-key: ${ALIYUN_ACCESS_KEY_SECRET:}
    oss:
      region: ${ALIYUN_OSS_REGION:cn-beijing}
      endpoint: ${ALIYUN_OSS_ENDPOINT:oss-cn-beijing.aliyuncs.com}
      bucket: ${ALIYUN_OSS_BUCKET_NAME:}
    vod:
      region-id: ${ALIYUN_VOD_REGION:cn-shanghai} # 决定服务接入点
      url-key: ${ALIYUN_VOD_URL_KEY:} # URL 鉴权主 Key，必填才能出签名
      workflow-id: ${ALIYUN_VOD_WORKFLOW_ID:} # 可选
      template-group-id: ${ALIYUN_VOD_TEMPLATE_GROUP_ID:} # 可选
    mns: # 可选：不配则事件通知消费自动停用
      endpoint: ${ALIYUN_MNS_ENDPOINT:}
      queue: ${ALIYUN_MNS_QUEUE:}
      event-types: TranscodeComplete # 要处理的事件类型，逗号分隔
      batch-size: 15 # MNS 上限 16
      wait-seconds: 20 # 长轮询秒数，1~30
      max-retry: 3 # 超过后丢弃，避免脏消息无限重投
      enabled: true
```

> `tj.platform.file` / `tj.platform.media` 不配成 `ALI` **服务启动即失败**
> （`IFileStorage` / `IMediaStorage` 是服务层的必需依赖）。
> `url-key` 为空时播放签名会快速失败并报"点播播放密钥不能为空"。
> `tj.ali.mns` 整块可以完全不配 —— 此时事件通知消费只是空转，
> 并按分钟限流打一条告警，服务照常启动。

---

## 6. 已知行为与边界

| 场景                          | 行为                                                                   |
| ----------------------------- | ---------------------------------------------------------------------- |
| 视频还在转码                  | `mediaUrl` / `media_url` 为 `null`，`status` 记 `UPLOADED`；接口不报错 |
| 转码完成                      | `status` 记 `PROCESSED`，`mediaUrl` 有值                               |
| 转码未完成时请求播放签名      | 抛"视频尚未转码完成，暂时无法获取播放地址"                             |
| `GetPlayInfo` 返回多路流      | 优先 mp4，同格式取码率最高                                             |
| 点播返回的地址已带 `auth_key` | 会用服务端新算的替换，**结果里只有一个 `auth_key`**                    |

**转码完成的通知机制**：由 `Task/VodEventNotifyTask` 消费 MNS 队列里的点播事件通知实现。
迁移前腾讯云版本靠 `PullEvents` 主动拉取任务流事件；阿里云没有该接口，改为「点播控制台配置事件通知 → MNS 队列 → 本任务长轮询消费」。

| 情况                                        | 行为                                                                     |
| ------------------------------------------- | ------------------------------------------------------------------------ |
| 只配了 `tj.ali.mns.*`，但控制台没开事件通知 | 任务持续长轮询，队列一直为空，媒资状态不会有变化                         |
| 事件类型不在 `tj.ali.mns.event-types` 里    | 记 debug 日志后**确认（删除）消息**，不触发回查                          |
| 事件到了但媒资记录还不存在                  | `updateMediaProcedureResult` 会直接新增记录                              |
| 回查点播失败 / 写库失败                     | **不删消息**，等 MNS 重新投递；重投次数超过 `max-retry` 才丢弃并打 error |
| 转码失败（事件 `Status=fail`）              | 回查后状态仍是 `UPLOADED`，不会变 `PROCESSED`，错误码看任务日志          |

### 6.1 控制台需要做的配置

1. **MNS 建队列**：与点播同地域（如 `cn-shanghai`）新建队列并记下队列名；
   接入点形如 `http://1234567890.mns.cn-shanghai.aliyuncs.com`（MNS 控制台首页可见）。
2. **点播开事件通知**：点播控制台 → 配置管理 → 事件通知 → 开启；
   通知方式选 **MNS**，选中上一步的队列，事件类型至少勾选 **全部清晰度转码完成**。
3. **配置注入**：把接入点与队列名写进 `tj.ali.mns.*`，或用环境变量
   `ALIYUN_MNS_ENDPOINT` / `ALIYUN_MNS_QUEUE`。
4. **权限**：所用 AccessKey 需要 `mns:ReceiveMessage` + `mns:DeleteMessage`
   （RAM 可用 `AliyunMNSFullAccess` 或自定义策略）。

> 控制台勾选的事件类型必须和 `tj.ali.mns.event-types` 对得上，否则消息会被当作
> "不关心的事件"直接确认丢弃。若勾的是「上传完成」等类型，就把对应事件名
> （如 `FileUploadComplete`）加进该配置。

---

## 7. 排查手册

| 现象                              | 排查方向                                                                                              |
| --------------------------------- | ----------------------------------------------------------------------------------------------------- |
| 上传 403                          | 是否用了 `SignerV1`；临时凭证是否过期（VOD 凭证有效期约 3000 秒）                                     |
| 播放 403                          | `url-key` 与点播控制台的 URL 鉴权主 Key 是否一致；域名是否开启了 URL 鉴权；`URI` 是否用了真实转码路径 |
| 播放地址为 null                   | 视频是否已转码完成（点播控制台看状态）                                                                |
| 签名生成报错                      | `tj.ali.vod.url-key` 是否配置                                                                         |
| 启动失败                          | `tj.platform.file` / `tj.platform.media` 是否配成 `ALI`                                               |
| 转码完成后状态不变                | 控制台是否开了事件通知；`tj.ali.mns.endpoint/queue` 是否配；事件类型是否与 `event-types` 匹配         |
| 启动日志有"未配置 tj.ali.mns"告警 | 属正常降级，媒资状态将不会自动刷新                                                                    |

---

## 8. 相关工具

| 工具                     | 用途                                                        |
| ------------------------ | ----------------------------------------------------------- |
| `tools/check_schema.py`  | 实体注解 ↔ `db/schema.sql` 一致性（离线）                   |
| `tools/verify_db.py`     | 实体注解 ↔ 真实 MySQL `information_schema` 对撞（最强校验） |
| `tools/audit.py`         | 综合体检：schema 语法、实体、Swagger 残留、孤立实体         |
| `tools/check_javadoc.py` | Javadoc 规范（文档块必须 `/**`）                            |
