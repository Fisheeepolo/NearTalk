# NearTalk 0.4.1 · 安卓访客扫码与兼容性

**一人安装 App，另一人打开访客网页，双方都可以说话。** App 端按住说话，网页端点按开始和结束。确认后发送文字，双方直接看屏幕。网页更新独立于安装包，已有 0.4.0 主机也能接收新网页确认后的文字。要去掉安卓播放入口，主机需升级到 [0.4.1](https://github.com/Fisheeepolo/NearTalk/releases/tag/v0.4.1)。

**没有 Google 服务，先试系统相机自带的扫码功能。** 免安装聊天还需要当地网络能打开网页、扫码工具保留完整邀请、浏览器支持蓝牙。已使用安卓模拟器中的 Chromium 实测，以下厂商组合仍待真机验证。暂不覆盖 iPhone。

## 当面使用

1. **出码方**在安卓 NearTalk 中备好双方语言的离线包，点「邀请访客」→「免安装网页聊天」。两机靠近、开蓝牙并保持亮屏，在 90 秒倒计时内扫码和选设备。
2. **访客**用系统相机或可信的扫一扫，确认打开的是 `https://fisheeepolo.github.io/NearTalk/`。首次加载需要联网。看到「加入临时聊天」后选语言，点「蓝牙连接」，按提示允许访问附近设备，从弹窗选择对方手机。部分系统把没有名称的设备显示为 Unknown or Unsupported Device。列表按本次服务筛选，若不能确认设备，取消并当面重新出码。无需先在系统设置配对。
3. **访客说话**时，先清空输入框，再点「点按说话」。首次确认下载约 34 MB，等待完成后再点一次。分别允许网站和浏览器使用麦克风，看到录音倒计时再讲话。点「结束录音」或等待 15 秒，核对可编辑草稿，点箭头发送。点「取消」或「丢弃草稿」不会发消息。
4. **双方**各发一句话，确认对方收到原文。出码手机负责双向翻译，网页无需翻译包。缺包或同语言时仅传原文。打字不需要麦克风或听写包。结束或掉线后重新出码。

**微信等应用内用不了蓝牙时**，优先从扫码结果直接用外部浏览器打开。若已看到「换个浏览器连接」，点「复制私密邀请链接」并确认，仅粘贴到本机兼容浏览器的地址栏，用后清除剪贴板。页面会清掉地址栏里的邀请，直接复制当前网址或刷新可能丢失邀请。若只见「面对面聊天」、复制受限或超时，换系统相机扫新码。遇到安全警告请停止。

**找不到麦克风按钮**，确认已进入聊天，输入框内没有文字。打开下载页、还没选蓝牙设备或有文字草稿时均不会显示按钮。旧页面请退出后用新邀请重新打开。无法下载时可以继续打字。语音包只在用户确认后从同站获取并校验，保存在浏览器的站点缓存中。缓存被清理后要重新下载，禁止保存时仅当前页面可用。

**没网或网页用不了**，双方已安装时用「出示连接码」和应用内「扫一扫」走蓝牙。只有一台已安装时，点「同机互译」，轮流输入并点自己的语言。自由输入翻译需先备好模型。安卓同机互译和已加载的访客首页均有「旅行短句」。短句无需下载模型，可当面放大出示，不向对方发送。「出示下载码」生成的 `#download` 只通往安装页，可重复使用。

## 分开判断兼容性

| 环节 | 有依据的候选与限制 |
| --- | --- |
| 识别二维码 | [三星相机](https://www.samsung.com/uk/support/mobile-devices/how-to-scan-qr-code-on-your-galaxy-phone-or-tablet/)、[华为 P40 lite 智慧视觉](https://consumer.huawei.com/uk/support/content/en-gb01115197/)、[POCO F6 相机](https://www.mi.com/global/support/faq/details/KA-301978/)有扫码说明，具体机型和地区版本要单测。NearTalk 内置扫码用 [CameraX 和 ZXing](../android/app/src/main/java/app/neartalk/QrCamera.java)，不调用依赖 Play 服务的 [Google Code Scanner](https://developers.google.com/ml-kit/vision/barcode-scanning/code-scanner)。 |
| 打开网址 | [微信扫一扫](https://developers.weixin.qq.com/doc/service/guide/h5/start.html)、[LINE 扫码](https://help.line.me/line/smartphone?contentId=20015052&lang=en)、[韩国 NAVER 镜头 → QR/条码](https://help.naver.com/service/5630/contents/9728?lang=ko&osType=COMMONOS)可作为入口。要分别检查拦截、跳转后是否保留邀请、实际由哪个浏览器打开。 |
| 网页蓝牙 | 优先试安卓 [Samsung Internet](https://samsunginternet.github.io/docs/web-bluetooth) 或 [Chrome](https://developer.chrome.com/docs/capabilities/bluetooth)。[兼容表](https://caniuse.com/web-bluetooth)另列 Opera Mobile、UC 安卓版有支持记录，Opera Mini、Firefox 安卓版不支持。[标准 Android WebView](https://developer.mozilla.org/en-US/docs/Web/API/Bluetooth/requestDevice#browser_compatibility) 缺少设备选择接口。微信等内置浏览器需按版本实测。 |
| 权限和通信 | [访客页](../web/app.js)须在顶层 HTTPS 页面打开。[连接](../web/ble.js)需要 Web Bluetooth 和 Web Crypto，用户点按钮后才请求设备。相机授权和[安卓蓝牙权限](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions)分开。Android 12 起检查「附近设备」，旧系统扫描可能需定位权限及定位开关。 |
| 网页语音 | 需要 [麦克风授权](https://developer.mozilla.org/en-US/docs/Web/API/MediaDevices/getUserMedia)、MediaRecorder、离线音频解码、专用 Worker 和 WebAssembly SIMD。使用本机 [Whisper Tiny](https://huggingface.co/ggerganov/whisper.cpp) 听写，先选对说话语言。中文按普通话测试，世界语和爱尔兰语请打字。识别效果因设备、语种和环境而异。 |
| Google 服务和模型 | 访客页无需 Google 账号、Google Play 服务（GMS）接口或指定 Chrome。扫码工具、浏览器本身及其安装渠道需另查。主机的简体中文 ↔ 英语可用已就绪的 OPUS-MT。[ML Kit 标准翻译模型](https://developers.google.com/ml-kit/tips/installation-paths)按需下载，需另测无 GMS 启动、下载可达性和断网翻译。 |

**隐私**　`https://fisheeepolo.github.io/NearTalk/#NT3:…` 中的邀请含临时密钥，只给面前的人看。浏览器不会将 [`#` 后的片段](https://developer.mozilla.org/en-US/docs/Web/URI/Reference/Fragment)随网页请求发出，但扫码软件、网页脚本和剪贴板可能看到完整邀请。[GitHub Pages](https://docs.github.com/en/pages/getting-started-with-github-pages/what-is-github-pages) 会记录访问 IP。聊天走低功耗蓝牙（BLE），不经聊天服务器。勿截图、转发、上传解码或把邀请贴进搜索框。

## 微信小程序可行性（研究项，未接入）

**可做主动连接的访客，0.4.1 暂缓。** 小程序用 JavaScript 或 [TypeScript](https://github.com/wechat-miniprogram/api-typings) 调用微信原生 BLE 接口，独立于网页蓝牙。安卓 Java 继续广播、提供 GATT 服务和本机翻译，无需新增聊天服务器。若微信内网页连接失败频繁，再评估小程序的审核和维护成本。

- 优先在小程序内用 [wx.scanCode](https://developers.weixin.qq.com/miniprogram/dev/api/device/scan/wx.scanCode.html) 当面扫访客码。微信直接[扫普通链接进小程序](https://developers.weixin.qq.com/miniprogram/introduction/qrcode.html)须核实域名 ICP 备案、归属校验和规则发布，现有 GitHub Pages 地址未确认符合条件。用假邀请验证启动参数 `q` 是否保留完整片段，勿把密钥移入查询参数。
- 按[隐私指引](https://developers.weixin.qq.com/miniprogram/dev/framework/user-privacy/PrivacyAuthorize.html)取得用户同意、[蓝牙授权](https://developers.weixin.qq.com/miniprogram/dev/api/device/bluetooth/wx.openBluetoothAdapter.html)和系统权限。按[中心设备流程](https://developers.weixin.qq.com/miniprogram/dev/framework/device/ble.html)用本次服务 UUID 搜索，找到即停扫，连接、发现特征、订阅通知。用[有响应写入](https://developers.weixin.qq.com/miniprogram/dev/api/device/bluetooth-ble/wx.writeBLECharacteristicValue.html)（`writeType: 'write'`）串行发送，每片最多 20 字节。待测订阅后首写报错 10008、断线清理、NT3 加密握手和回执。需另验加密库，不能假定有浏览器的 Web Crypto。

## 安卓真机验收（各行均待测）

先在目标网络打开 `https://fisheeepolo.github.io/NearTalk/`，简体中文界面应显示「面对面聊天」。若返回 404 或页面资源加载失败，先记录网页不可用，蓝牙能力留待复测。

| 组合或操作 | 通过标准或待记录结果 |
| --- | --- |
| 无 GMS 访客，华为或小米系统扫码 → Samsung Internet、UC 各测一次 | 记录浏览器可用性、识码、加载、邀请、授权选机、握手各步结果。双方各发一句，核对原文、回执和译文。 |
| 微信扫一扫 → 内置页及外部浏览器 | 分记内置直连和换浏览器结果。取消复制时剪贴板不变。丢片段、被拦截或复制失败可改扫新码。 |
| 日本或泰国 LINE、韩国 NAVER、三星相机 → Chrome 或 Opera Mobile | 分地区和入口复测，记录网络可达性和最终浏览器。每条路径独立判断，打开网页只算加载成功。 |
| Firefox、标准 WebView、拒绝附近设备、取消选机、关闭蓝牙 | 无虚假连接或送达。按提示换浏览器、恢复权限或开蓝牙后能用新码重试。 |
| 空片段、下载码、超时、刷新、断连、结束 | 无效码和下载码不能加入。旧码不能恢复已结束的聊天，重新出码能连接。 |
| 无 GMS 主机，简中 ↔ 英语 OPUS-MT、标准包、缺包各测 | 访客页加载并连上后关双方数据和 Wi-Fi，保持页面前台。核对双向译文或缺包原文，再断网分别测应用内扫码和同机互译。 |

记录日期、地区、两机型号和系统、GMS 状态、应用与浏览器版本、网络、模型状态、失败步骤及错误码。不要记录邀请、设备地址或聊天内容。
