# NearTalk · 面对面离线翻译

两个人说不同的语言，可以轮流用一部手机，也可以扫码后各用自己的手机。**双机聊天通过低功耗蓝牙直连，只需一台手机备齐双方语言。** 无需登录、热点、聊天服务器或翻译服务器。

**[下载 Android 0.3.0](https://fisheeepolo.github.io/NearTalk/#download)**　·　[两个 APK 和校验文件](https://github.com/Fisheeepolo/NearTalk/releases/tag/v0.3.0)　·　[验证记录](docs/TESTS.md)　·　[通信协议](PROTOCOL.md)

<p>
  <img src="docs/home-03.png" alt="选择双机、同机或邀请访客" width="30%">
  <img src="docs/translate-03.png" alt="只在一台设备运行中英 OPUS-MT 翻译" width="30%">
  <img src="docs/travel-03.png" alt="无需语言包的当面旅行短句" width="30%">
</p>

## 两台安卓手机怎么装

**两台手机都扫下方同一个下载码。** 它直接下载 [中英完整版 · 244.4 MB](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.3.0/NearTalk-0.3.0-OPUS.apk)。支持 Android 8.0 及以上。首次离线解包另留约 251 MiB 空间。

<a href="https://github.com/Fisheeepolo/NearTalk/releases/download/v0.3.0/NearTalk-0.3.0-OPUS.apk"><img src="docs/download-0.3.0.png" width="245" alt="两台安卓手机通用，直接下载 NearTalk 0.3.0 中英完整版"></a>

1. 安装后，一台选简体中文，另一台选 English。等待「中英 OPUS-MT 已启用」。两台都可以出示连接码，也可以扫码。
2. 关闭移动数据和 Wi-Fi，打开蓝牙，保持应用在前台。一台点「出示连接码」，另一台在 NearTalk 里点「扫一扫」。允许附近设备和扫码所需的相机权限，90 秒内扫码。上方下载码只用来安装。
3. 各点一次「发送测试消息」，再输入两句不同的话。双方都有 OPUS 时默认由出码方承担双向翻译。收件方负责翻译时，发送方只见自己的原文和送达状态。
4. 想试中日、中泰或其他组合，在一台手机的「语言与离线包」中选好两门语言，联网点「保存并准备离线包」。等都显示离线可用后断网，重新扫码。另一台只设置惯用语言即可。

### 只让一台手机准备中英模型

任选一台安装完整版。另一台可安装 [普通版 · 84.8 MB](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.3.0/NearTalk-0.3.0.apk)，选 English，点「保存语言，暂不下载」或 Continue without downloading。确认此机没有中英 OPUS 或标准中文包。交换出码角色，两轮都应由有模型的手机负责双向翻译。

两个安装包使用同一应用 ID 和签名，可覆盖安装 0.2.0。覆盖安装会保留原有模型和语言偏好。两台都装普通版也可以，在其中一台提前准备好所需模型即可。

## 只有一台手机装了 NearTalk

- **同机互译**　首页进入后，选择左右两门语言。轮流输入，每个人点自己的语言按钮。自由输入需要相应离线包，离开页面会清空对话。聊天期间无需网络、相机或蓝牙。
- **旅行短句**　同机互译里点「旅行短句」，或打开[访客首页](https://fisheeepolo.github.io/NearTalk/)。用两个选择器切换出示语言，点句子放大。安卓还可旋转译文给对面的人看。短句不会发送，也不会自动改写聊天内容。
- **出示下载码**　选择「邀请访客」→「出示下载码」，让对方用相机或扫码工具打开安装页。可反复分享，下载需要网络。
- **免安装网页聊天**　选择「邀请访客」→「免安装网页聊天」。访客用相机或可信工具扫码，选惯用语言，点「蓝牙连接」，确认附近设备。首次加载静态网页需要网络，消息走蓝牙，翻译在出码手机完成。网页不要求登录 Google。只有打开网页的浏览器支持 Web Bluetooth 才能连接。部分内置浏览器需要改用外部浏览器，详见[扫码说明与兼容性](docs/GUEST-COMPATIBILITY.md)。

请区分下载码与临时邀请。**临时邀请含会话密钥，仅向眼前的对方展示**。别把它发到社交平台、搜索框或在线解码网站。直接访问公开首页不会自动进入某个人的聊天。

## 离线翻译范围

- **OPUS-MT** 使用 Helsinki-NLP 的简体中文 ⇄ 英语模型，手机端每步保留最多 4 个候选。完整版内置模型，普通版可以在设置中自行下载。可停用、删除或恢复。两种构建方式见 [OPUS 说明](docs/OPUS.md)和[归属与许可](android/app/src/main/assets/OPUS-NOTICES.txt)。
- **标准翻译** 由 [Google Translate](https://cloud.google.com/translate) 通过 [ML Kit](https://developers.google.com/ml-kit/language/translation) 提供。60 个语言选项对应 59 个代码，英语内置，简繁中文共用模型，输出可能为简体。非英语组合经英语中转，可能出现语义偏差。[翻译免责声明](https://cloud.google.com/translate/attribution#disclaimer)
- **固定短句** 提供 69 个语言选项，每个 12 句。额外 9 种为高棉语、老挝语、缅甸语、尼泊尔语、僧伽罗语、蒙古语、乌兹别克语、哈萨克语和塞尔维亚语，仅供当面出示。选择对应目的地时可以直接查阅。短句经过 AI 交叉复核，尚未由各语种母语者验收。地区推荐基于 [Unicode CLDR 48](https://github.com/unicode-org/cldr-json/tree/48.0.0)，见[许可](shared/UNICODE-LICENSE.txt)。
- 核对原文，尤其留意金额、时间、否定和预订。安卓和访客页会提示部分未能对应的时间与编号，可能误报或漏报。应用不会自动替你改写意图。语音录入仍在实验阶段，本版没有麦克风功能。

## 连接与隐私

原文最多 600 个 UTF-8 字节，译文最多 1,800 字节。先传原文，后补译文。「已送达」只表示对端收到原文。翻译失败保留原文。内存中显示最近 150 条消息。应用没有聊天记录数据库，本机保存语言与离线包偏好。对方截屏、系统任务预览、输入法和扫码工具仍可能接触内容。协议尚未经过独立安全审计，请用非敏感内容测试。

扫码后按双向翻译能力选出一台手机。中英 OPUS 优先，同等能力由出码方负责。两台均有能力时单条失败可回退。双方各有一个语言包无法拼成一套。两边都缺包时只传原文。0.2.0 与 0.3.0 混用时让 0.2.0 出码、0.3.0 扫码，仅支持旧版能力。

安卓联网权限用于准备模型，第三方 SDK 可能发送统计和诊断数据，详见 [ML Kit 数据说明](https://developers.google.com/ml-kit/android-data-disclosure)。网页由 GitHub Pages 静态托管，请求网页会带来访问记录。聊天内容不交给翻译服务器。

如果连接失败，请靠近并保持亮屏，允许「附近设备」，Android 8–11 也可能需要定位权限和系统定位开关。无法广播时交换角色。下载模型失败时检查存储和下载服务可达性。掉线后重新出码。反馈问题时请附机型、系统、扫码角色、错误标识和耗时，避免提供聊天内容、设备地址和邀请截图。

## 运行源码

- Android 主体用 Java 编写。使用 JDK 17、SDK 36 和 [Gradle Wrapper](android)。在 android 目录运行 `./gradlew :app:assembleDebug :app:testDebugUnitTest`，Windows 使用 `gradlew.bat`。中文路径下遇到测试进程找不到类时加 `-PntBuildDir=C:\NearTalkBuild\test`。调试包的模型目录独立。带权重版本按 [OPUS 说明](docs/OPUS.md)构建。
- 访客网页在 [web](web) 内。生产使用 HTTPS。JDK 17 与 Node 24 可运行 `node checks/guest.mjs`。用 `python checks/phrases.py` 核对短句表，更新网页数据时加 `--write`。
- iOS 提供 [SwiftUI 和 Core Bluetooth 源码](ios/NearTalk)。在有 Xcode 与 CocoaPods 的 Mac 上执行 `cd ios && pod install --repo-update`，打开生成的工作区并设置签名团队和 Bundle ID。Java/Swift 协议已互测，完整 iOS 应用仍待 Xcode 和真机验证。此次只发布安卓安装包。

## English quick start

Both Android phones can scan the same download code above to install the OPUS APK. To test a single translator, install the standard APK on one phone and skip model downloads on that phone. Choose Simplified Chinese on the first and English on the second. Wait for OPUS-MT to be ready, then disconnect both phones from the internet, keep Bluetooth on and select **Show my code** and **Scan a code**. Only one phone needs the models. Other language pairs use standard packs prepared on the same device. Use **One phone** to share a screen, or **Invite guest** for the download page and a temporary Web Bluetooth invitation. The guest page needs internet for its first load. Check the original before relying on translations.
