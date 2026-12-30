# NearTalk 联网中转与在线翻译接口契约（v1 · 定稿）

状态：**已冻结**（2026-12-31，冲刺基线 `v0.4.2` / `66fe6b8`）。  
本契约覆盖 R2、R3、R4、R8、R9、R10、R12；原有蓝牙离线协议（`NT2` / `NT3`）完整保留，见 [PROTOCOL.md](../PROTOCOL.md)。

## 1. 架构与安全边界

- **上海后端（Spring Boot）**：提供临时双人内存房间、WSS 密文中转、在线翻译代理与服务能力查询；无数据库、无账号、不落盘聊天或译文。
- **芯创云模型服务（Python FastAPI + CTranslate2）**：单常驻进程加载 `M2M100 418M INT8`，仅监听 `127.0.0.1:18100`，通过加密隧道供上海后端调用，不直接暴露公网。
- **端侧加密与隔离**：
  - 聊天消息沿用 `NT3`（AES-256-GCM，AAD = `NT3|<uuid>|<H|C>|<counter>`）。中转只转发密文二进制帧，不知道也不存储聊天密钥。
  - 语音听写完全留在客户端（Android SenseVoiceSmall / Web Whisper Tiny），音频不上传服务端。
  - 在线翻译为独立 HTTPS 接口，需用户知情授权后发送单句待译原文；可随时关闭并回退本机翻译。
  - 日志严禁输出原文、译文、邀请码、票据、聊天密钥或 `Authorization` 头。

## 2. 联网邀请格式（`#R1:`）

联网邀请与蓝牙邀请（`NT2:` / `NT3:`）严格分离，永不复用。

```text
<WEB_BASE>#R1:<roomId>:<guestTicket>:<sessionUuid>:<key>
```

| 字段 | 约束 | 归属 |
| --- | --- | --- |
| 前缀 | 固定 `R1:` | 区分于 `NT2:` / `NT3:` |
| `roomId` | `[A-Za-z0-9_-]{16,32}`（服务端签发 22 字符 Base64URL） | 服务端房间标识 |
| `guestTicket` | `[A-Za-z0-9_-]{32,48}`（服务端签发 43 字符 Base64URL，一次性） | 仅用于访客 WSS `join` |
| `sessionUuid` | 规范小写 UUIDv4（36 字符，version=4，variant=`10xx`） | 仅端侧 NT3 AAD |
| `key` | 32 字节随机密钥的无填充 Base64URL（43 字符，末字符 `[AEIMQUYcgkosw048]`） | 仅端侧 AES-256-GCM |

安全约束：
1. `hostTicket` 仅保存在主机内存，绝不进入二维码或 URL。
2. `sessionUuid` 与 `key` 绝不发送给服务端。
3. 浏览器打开 URL 后须立即通过 `history.replaceState` 清理 `location.hash` 与 `location.search`。
4. 主机必须在 `POST /v1/rooms` 且 WSS `join(role="host")` 返回 `waiting` 后才展示二维码。

## 3. 支持的在线翻译语种

支持 10 个核心语种（11 个前端语言标签）：

`zh-Hans`, `zh-Hant`, `en`, `ja`, `ko`, `fr`, `de`, `es`, `ru`, `pt`, `it`

- `zh-Hans` 与 `zh-Hant` 在 M2M100 中均映射至 `zh`；两者之间互译返回 `400 SAME_LANGUAGE`。
- 若客户端选中该集合之外的语种，在线翻译返回 `400 UNSUPPORTED_LANGUAGE`，客户端自动回退本机翻译或保留原文。

## 4. 上海 Spring Boot 对外接口

内部路由根路径为 `/v1/...`；公网经 Nginx 反向代理暴露于 `/neartalk/api/v1/...`。所有响应均附 `Cache-Control: no-store`。

### 4.1 `GET /v1/capabilities`

探测真实服务可达性（在线判定以本接口或 WSS 真实连接为准，不依赖系统网络图标）。

- 响应 `200 OK`：
```json
{
  "service": "neartalk-relay",
  "version": "1.0.0",
  "relay": {
    "enabled": true,
    "inviteTtlSec": 90,
    "sessionMaxSec": 3600,
    "idleTimeoutSec": 600,
    "maxFrameBytes": 1835
  },
  "translation": {
    "enabled": true,
    "available": true,
    "engine": "m2m100-418m-int8",
    "provider": "NearTalk Self-Hosted",
    "languages": ["zh-Hans","zh-Hant","en","ja","ko","fr","de","es","ru","pt","it"],
    "maxTextBytes": 600,
    "timeoutMs": 12000
  }
}
```

### 4.2 `POST /v1/rooms`

创建 2 人临时内存房间。按来源 IP 令牌桶限流（默认 20 次/分钟）。

- 请求体：`{}`（可选 `{"clientVersion":"0.5.0"}`）
- 响应 `201 Created`：
```json
{
  "roomId": "22-char-base64url",
  "hostTicket": "43-char-base64url",
  "guestTicket": "43-char-base64url",
  "expiresAt": "2026-12-31T08:01:30Z",
  "ttlSec": 90
}
```

### 4.3 `WSS /v1/relay`

- 浏览器握手须校验 `Origin` 在白名单内；原生客户端无 `Origin` 时放行。
- 连接后 5 秒内必须发送首条文本帧 `join`，票据不进 URL。

#### 文本控制帧（JSON）

1. **客户端 → 服务端 `join`**（首条帧）：
```json
{"type":"join","roomId":"...","role":"host","ticket":"..."}
```
`role` 仅允许 `"host"` 或 `"guest"`。同一角色槽位原子占位，一次性消费票据。

2. **服务端 → 客户端 `waiting`**（主机占位成功，进入 90 秒等待扫码期）：
```json
{"type":"waiting","roomId":"...","expiresAt":"2026-12-31T08:01:30Z","ttlSec":90,"serviceToken":"...","translationAvailable":true}
```

3. **服务端 → 双方 `paired`**（访客在有效期内占位成功，同时下发给主机与访客）：
```json
{"type":"paired","roomId":"...","role":"guest","serviceToken":"...","translationAvailable":true}
```

4. **服务端 → 客户端 `rejected`**（随后关闭连接）：
```json
{"type":"rejected","code":"ROOM_NOT_FOUND|ROOM_EXPIRED|ROOM_FULL|INVALID_TICKET|HOST_NOT_READY|BAD_REQUEST","message":"..."}
```

5. **心跳**：
- 客户端 → 服务端：`{"type":"ping","ts":1735600000000}`
- 服务端 → 客户端：`{"type":"pong","ts":1735600000000}`

6. **主动离开与断开通知**：
- 客户端 → 服务端：`{"type":"leave"}`
- 服务端 → 剩余端：`{"type":"peerLeft","reason":"left|disconnected"}`
- 服务端 → 主机（等待超时）：`{"type":"expired","reason":"invite_timeout"}`

#### 二进制聊天帧（NT3 密文）

- 仅房间状态为 `PAIRED` 后允许收发。
- 每条 WebSocket Binary Message 精确承载**一条完整 NT3 加密帧**：
  - 长度范围：`31` 至 `1835` 字节（前 2 字节为大端无符号长度 `L`，满足 `L == payload.length - 2` 且 `29 <= L <= 1833`）。
- 服务端校验长度后按 FIFO 串行原样转发至对端；非法长度或未配对发送时关闭连接。
- 配对后双方立即按现有 NT3 规则完成加密握手（C 发 `HELLO` → H 回 `WELCOME` → C 发 `READY(0)` → H 回 `CONFIRM(rank)`），再收发 `TEXT` / `RECEIPT` / `TRANSLATION` / `OPUS_TRANSLATION` / `BYE`。
- **回执红线**：只有收到对端加密 `RECEIPT` 帧才可标记该条消息「已送达」。

### 4.4 `POST /v1/translations`

在线翻译接口。支持两种合法调用来源：
1. 联网房间成员：携带 `Authorization: Bearer <serviceToken>`（房间关闭即失效）。
2. 同机互译在线模式：携带请求头 `X-NearTalk-Mode: same-phone`（单 IP 更严格限流）。

- 请求体：
```json
{
  "requestId": "req-01",
  "source": "zh-Hans",
  "target": "en",
  "text": "去市中心的巴士几点发车？",
  "consent": true
}
```
- 响应 `200 OK`：
```json
{
  "requestId": "req-01",
  "text": "What time does the bus to downtown leave?",
  "source": "zh-Hans",
  "target": "en",
  "engine": "m2m100-418m-int8",
  "elapsedMs": 580
}
```

### 4.5 统一错误格式

```json
{
  "code": "TRANSLATION_TIMEOUT",
  "message": "Translation request timed out",
  "retryable": true,
  "requestId": "req-01"
}
```

| HTTP | `code` | `retryable` | 含义 |
| --- | --- | --- | --- |
| 400 | `BAD_REQUEST` / `CONSENT_REQUIRED` / `UNSUPPORTED_LANGUAGE` / `SAME_LANGUAGE` | `false` | 参数或语种非法 |
| 401 | `UNAUTHORIZED` | `false` | 凭据缺失、无效或房间已结束 |
| 413 | `PAYLOAD_TOO_LARGE` | `false` | `text` 超过 600 UTF-8 字节 |
| 429 | `RATE_LIMITED` | `true` | 触发限流 |
| 503 | `MODEL_UNAVAILABLE` / `QUEUE_FULL` | `true` | 翻译服务不可达或队列满 |
| 504 | `TRANSLATION_TIMEOUT` | `true` | 翻译超时 |

## 5. 芯创云内部模型接口（仅 `127.0.0.1:18100`）

- 鉴权头：`X-Internal-Token: <shared-secret>`
- `GET /health` → `{"ok":true,"ready":true,"engine":"m2m100-418m-int8","languages":[...],"queueSize":0,"maxQueue":16}`
- `POST /translate`：
  - 请求：`{"requestId":"...","source":"zh-Hans","target":"en","text":"..."}`
  - 响应：`{"requestId":"...","text":"...","source":"zh-Hans","target":"en","engine":"m2m100-418m-int8","elapsedMs":420}`

## 6. 跨端状态与回退语义

1. **消息唯一键**：`(sessionEpoch, direction, id)`；翻译请求另绑定 `requestId`。切换会话、退出或关闭在线翻译时，旧响应必须丢弃。
2. **翻译来源枚举**（绝不混淆或伪造）：
   - `online`：在线翻译 · M2M100
   - `opus`：本地翻译 · OPUS-MT
   - `standard`：本地翻译 · ML Kit
   - `host_opus` / `host_standard`：本地补译（主机）
3. **翻译超时但 WSS 正常**：聊天继续收发；Android 本机有包则本地补译并可通过 NT3 回传给访客；无包则保留原文与重试/短句入口。
4. **WSS 断开或整机断网**：暂停联网发送，保留消息历史与未提交草稿，未获对端 `RECEIPT` 的消息标为「送达未知」，不自动重发；提供重新出码、当面翻译、蓝牙直连与结束清空入口。
