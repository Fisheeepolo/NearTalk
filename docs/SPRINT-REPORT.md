# NearTalk 答辩冲刺验收报告（v1.0 完整版 R1–R12）

日期：2026-12-30 / 12-31 · 集成分支：`feat/neartalk-sprint`（基线 `v0.4.2` / `66fe6b8`）

## 1. 已交付并上线的四条工作线

| 工作线 | 位置 | 部署/构建状态 |
| --- | --- | --- |
| 芯创云 M2M100 翻译服务 | [translator/](../translator/) | 已部署常驻 `neartalk-translator.service`（`127.0.0.1:18100`，`M2M100 418M INT8`，单常驻进程 RSS ~600 MiB，机器可用内存 ~3.74 GiB） |
| 上海 Spring Boot 中转与翻译网关 | [server/](../server/) + [deploy/](../deploy/) | 已部署常驻 `neartalk-relay.service`（`127.0.0.1:18080`，RSS ~188 MiB，机器可用内存 ~2.26 GiB），Nginx 挂接现有 Let's Encrypt 正式 IP 证书（`https://47.116.21.242/neartalk/api/v1/*`），经受限 SSH 反向加密隧道连芯创云 |
| Web 访客（Vue 3 + TS + Vite） | [web-app/](../web-app/) | 已部署 `https://47.116.21.242/neartalk/`，定稿浅色深青绿 & 暗色方案 B 星夜靛蓝、12 界面语言含阿语 RTL、69×12 旅行短句、大字展示 180°、Whisper 离线听写校对、精确 CSP、保留 BLE 兼容 |
| Android 客户端（Java + XML + M3） | [android/](../android/) + [build-full-apk.sh](../build-full-apk.sh) | 已完成完整离线版构建（410 MB APK，内置 OPUS-MT + SenseVoiceSmall INT8 + Silero VAD + 定稿浅/暗色 XML 布局与色板 + 12 语种资源 + `ChatLink`/`RelayLink`/`OnlineTranslator`） |

## 2. 按环境分类的实测证据

### A. 模拟与单元测试
- **Android 单元测试**：`./android/gradlew -p android :app:testDebugUnitTest :app:lintDebug` → **15 suites, 62 tests passed (0 failures/errors)**（保留原有 60 项 + 新增 `RelayInviteTest` 2 项），**Android Lint 0 errors**。
- **既有离线基线全套回归（0 回归）**：
  - `python3 -B checks/phrases.py` → PASS (69 语言 × 12 短句，Android 与 Web 一致)
  - `python3 -B checks/test_prepare_voice.py` → 11 tests OK
  - `node checks/guest/worker.mjs` → PASS (12 语言、缓存校验、损坏处理、私密模式、14 样本)
  - `NT_CHROMIUM=... node checks/guest.mjs` → 全部 PASS（真实 Chrome + Java BLE 对端 + WebCrypto + 56,304 句对 + 模拟麦克风）
  - `python3 -B checks/interop.py` → Java ↔ Swift 12 组互通全部 PASS
  - `python3 -B checks/ios-qa/run.py` → Swift NT2/NT3 回归全部 PASS
- **Spring Boot 后端测试**：`mvn -f server/pom.xml test package` → `RoomManagerTest` + `RelayIntegrationTest` 全部 PASS（双访客并发抢票仅 1 人成功、过期/未就绪拒绝、双向二进制密文帧转发、504 超时不中断 WSS、退房即撤销 ServiceToken）。
- **芯创云 FastAPI 测试**：`PYTHONPATH=. pytest -v` → 4/4 PASSED（鉴权、语种与 600 字节边界、超时 504、队列满 503）。
- **Web 访客测试**：`npm run typecheck && npm run test` → `vue-tsc` 0 错误，Vitest 3 suites / 11 tests 全部 PASS。

### B. 真实线上服务实测（上海 `47.116.21.242` ↔ 加密隧道 ↔ 芯创云）
- **严格 TLS 验证**：`curl -sI https://47.116.21.242/neartalk/`（不加 `-k`）→ Let's Encrypt IP 证书校验通过，HTTP 200 OK；`GET /neartalk/api/v1/capabilities` 返回 `relay.enabled=true, translation.available=true`。
- **10 语种 + 15 条关键出境句实测**（`python3 checks/eval_m2m100.py`）：
  - 覆盖 `zh-Hans`, `en`, `ja`, `ko`, `fr`, `de`, `es`, `ru`, `pt`, `it` 全部 10 语种及 `A01–A21`, `R01–R03`，**27/27 返回非空译文**。
  - **服务端内部处理耗时（上海→隧道→芯创云 M2M100）**：**257–584 ms**。
  - **跨公网端到端耗时**：中位数 **1,354 ms**，P95 **1,559 ms**，最长 **2,160 ms**（短句中位与 P95 均 < 2 秒目标）。
  - **已知小模型质量边界**（已如实记录，答辩用已验证句 + 原文常驻 + 核对提醒 + 审校短句兜底）：R01 韩→中仍缺“付款”、R02 中→意漏“今天”、A17 中→英“花生”误译为 flower、A15 “改签”误译为 change the signature。

### C. 跨端实测（真实 Java 主机 ↔ 真实上海 WSS ↔ 无 Web Bluetooth 浏览器）
- **Chromium（Mac，显式移除 `navigator.bluetooth`）**：`node checks/relay_e2e.mjs` 全部 PASS：
  - 建房出 `#R1:` 码、地址栏哈希立即清除、第二访客抢同票被 `ROOM_FULL` 拒绝；
  - 双向 NT3 端侧加密文字 + 对端真实 `RECEIPT` 回执（发送中→已送达）；
  - 真实 M2M100 在线译文展示与来源标注（`在线翻译 · M2M100`）；
  - 模拟 `/v1/translations` 返回 504 超时：顶部出现超时横幅、文字聊天继续畅通、主机本地 OPUS 补译成功显示并标真实来源；
  - 模拟 WSS 断开：留在聊天页、历史消息与草稿完整保留、不自动重发；
  - 阿语 RTL (`dir="rtl"`)、旅行短句弹窗、320×568 / 390×844 / 1280×780 零横向溢出。
- **Mac WebKit（模拟 iOS Safari，无 Web Bluetooth；单独记录，不代替真机 iPhone）**：上述全部检查项目同样 100% PASS。

### D. 真机实测（第 1 台华为真机 `HUAWEI ALP-AL00` · 无 GMS · HarmonyOS 3.0.0 / Android 10 API 29）
- **安装与离线包首次自解压**：`adb install -r -t android/app/build/outputs/apk/debug/app-debug.apk`（410 MB 完整离线版）安装成功、冷启动 ~2.0s 零崩溃；无 GMS 环境下离线模型全部就位（设置页实拍确认 **`中英互译 · OPUS-MT：已启用`**、**`语音输入（SenseVoiceSmall INT8 + Silero VAD）：已启用`**）。
- **4G 移动网络严格 TLS 连通**：首页自动探测 `https://47.116.21.242/neartalk/api/v1/capabilities`（Let's Encrypt IP 证书，不跳过校验），正常显示 **「联网可用」**；浅色深青绿与暗色方案 B（星夜靛蓝 + 海岸夜景列车）切换及冷启动均无瑕疵（已现场发现并修复 API 29 卡片顶部圆角裁剪、冷启动暗色夜景插画加载、聊天页空横幅占位、语音按钮与大字展示暗色适配 4 项真机视觉细节）。
- **真机联网建房与真实跨端双向文字闭环（`checks/phone_e2e_join.mjs`）**：
  - 华为真机点击「邀请对方」→ 真实调用上海 `POST /v1/rooms` + `WSS /v1/relay` 生成 182 字符 `#R1:` 邀请二维码；
  - **Chromium（移除 `navigator.bluetooth`）与 Mac WebKit（模拟 iOS Safari，移除 `navigator.bluetooth`）** 分别识别华为真机屏幕二维码加入同一房间：
    - 网页发英文 → 华为真机端侧解密 NT3 并回发真实 `RECEIPT`（网页标 **`已送达`**），真机调用上海↔芯创云 M2M100 显示中文译文与 **`在线翻译 · M2M100`** 真实来源；
    - 华为真机发消息 → 网页收到原文并展示真实来源与 **`大字展示`**；
  - **实测双机微信扫码抢票保护**：另有一台华为手机（`PLR-AL30`）通过微信内置浏览器扫码并成功配对（`room paired`），随后自动化浏览器再扫同一一次性二维码被上海服务拒绝，实证一次性访客票据并发互斥生效。
- **真机当面翻译（在线 M2M100 + 本机离线 OPUS-MT 双模式实拍）与大字展示**：
  - 在线模式实测：`Where is the subway station?` → **`地铁站在哪里?`**（标注 **`在线翻译 · M2M100`**）；
  - 顶部一键切至离线模式实测：`Where is the train station?` → **`火车站在哪里?`**（标注 **`本地翻译 · OPUS-MT`**，完全在无 GMS 华为真机本地 ONNX 推理完成）；
  - 点击「放大文字」进入全屏大字展示（支持 180° 翻转与 A-/A+ 调节）。
- **真机实拍截图证据**：见 [docs/screenshots/](screenshots/)（`real-huawei-home.png`、`real-huawei-home-dark.png`、`real-huawei-invite-dark.png`、`real-huawei-chat-dark.png`、`real-huawei-chat-bidirectional.png`、`real-huawei-face-to-face.png`、`real-huawei-large-display.png`、`real-huawei-settings-dark.png`、`real-huawei-settings-bottom.png`、`real-browser-chromium-chat.png`、`real-browser-webkit-chat.png`）。

### E. 尚待第 2 台真机与人工语音配合的未测项
- **第 2 台鸿蒙/华为真机 USB 装包与双机蓝牙离线回归**：当前仅接入第 1 台华为真机（`ALP-AL00`），待接入第 2 台手机装包后完成：两台 App 蓝牙离线直连回归、关蓝牙联网码 + 华为自带浏览器实扫双向验证。
- **飞行模式离线语音听写**：麦克风实录需人工口说（普通话/英语），建议在手机开启飞行模式后按住说话核验 SenseVoiceSmall 离线识别与「校对原文 → 确认发送」流程。
- **真机 iPhone Safari**：按项目规划本次仅以 Mac WebKit 模拟验证，不代替真机 iPhone 实测。

## 3. AI 协作分工与执行记录（透明可核查）
- 主控（Antigravity）：需求与契约冻结、Spring Boot 后端与集成测试、FastAPI M2M100 服务、Web 协议层与主状态机、Android 核心逻辑与 `MainActivity.java` 集成、两台服务器真实部署、全套回归与跨端验收。
- DeepSeek（经 Orca `dsh`）：
  - 首次使用默认路由 `["ecnu","ecnu-max"]` 时工具返回 `429 quota_exceeded`（超过每 168 小时 credits 限制）。
  - 核对可用路由后切换至 `["deepseek-official","deepseek-flash"]` 顺利完成 4 张独立边界任务单（DSH-1 Web 12 语种词表与单测、DSH-2 Android 浅/暗色 `colors.xml` 与 12 语种 `strings.xml`、DSH-3 Web 3 个弹窗 Vue 组件、DSH-4 Android 16 个 Drawable 与 3 个核心 Layout XML），均经主控逐项审查、微调文案并跑通构建与测试。
