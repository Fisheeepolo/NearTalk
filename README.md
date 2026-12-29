# NearTalk · 面对面互译

两个人可以共用一部安卓手机，也可以各用一部。说话或打字，确认后直接看文字。双机通过蓝牙传递原文和译文，无需账号、热点或聊天服务器。

**[下载安卓完整版 0.4.2](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.2/NearTalk-0.4.2-Voice.apk)**　·　[下载二维码](docs/download-0.4.2.png)　·　[其他版本与校验文件](https://github.com/Fisheeepolo/NearTalk/releases/tag/v0.4.2)　·　[测试记录](docs/TESTS.md)

<p>
  <img src="docs/home-042.png" alt="首页有双机聊天、邀请访客和同机互译" width="31%">
  <img src="docs/translate-042.png" alt="同机互译，两个按钮分别对应两种语言" width="31%">
  <img src="docs/voice-chat-042.png" alt="双机聊天直接显示原文、译文和送达状态" width="31%">
</p>

## 选择一种用法

| 现场情况 | 怎么开始 |
| --- | --- |
| 两台都装了 NearTalk | 打开蓝牙。一台点「出示连接码」，另一台在 App 里点「扫一扫」。 |
| 只有一人装了 App | 点「邀请访客」。对方用相机扫码，在兼容的安卓浏览器选择语言，点「蓝牙连接」。 |
| 两人共用一部手机 | 点「同机互译」，选好两种语言。轮流按住自己语言的按钮说话，或打字后点「译成…」。 |

只想把应用分享给对方时，点「分享下载码」。**下载码可以重复使用，聊天码只在当面连接时出示。** 没网且对方没装 App，可以共用手机，也可以用「旅行短句」放大展示预置表达。

## 第一次试用

- **两部安卓手机可以装同一个包。** [完整版](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.2/NearTalk-0.4.2-Voice.apk)约 407 MB，含简体中文与英语双向翻译和五语听写。[普通版](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.2/NearTalk-0.4.2.apk)约 85 MB，模型按需下载。Android 8.0 及以上。已装 0.4.1 可直接覆盖升级。
- **点首页右上角的语言**，设置「我的语言」和「出行语言」。试中英时，两机分别选简体中文、English。完整版首次启动请等「中英互译」显示「已启用」。其他语言组合需要在一台手机上备齐双方的标准翻译包。
- **测试只由一台手机翻译**，可让一台装完整版，另一台干净安装普通版并跳过翻译包下载。换装普通版会保留原来的模型。连上后点顶部语言栏查看哪一台在翻译。听写由每台说话的设备自行完成。
- **说话或打字**。安卓按住说话，松开校对，上滑取消。首次授予麦克风权限后重新按住。双机聊天输入文字后，语音键会切换为发送键。双方只看到文字。详见[语音设置和限制](docs/VOICE.md)。

## 只有一台手机装了 NearTalk

访客码有效期 90 秒。网页首次加载需要联网，浏览器须支持 Web Bluetooth。应用内浏览器不支持时，用系统相机重新扫码并在兼容浏览器打开。无需先在系统设置里配对。

访客连上后，空输入框右侧是「点按说话」。首次使用请确认下载约 34 MB 的语音包，准备好后再次点按，允许麦克风。点「结束录音」，核对草稿再发送。打字无需下载语音包。出码的手机负责翻译。[访客界面](docs/guest-042.png) · [浏览器兼容说明](docs/GUEST-COMPATIBILITY.md) · [通信协议](PROTOCOL.md)

## 离线翻译范围

- **OPUS-MT** 使用 Helsinki-NLP 的简体中文 ⇄ 英语模型，手机端每步保留最多 4 个候选。完整版内置模型，普通版可以在设置中自行下载。可停用、删除或恢复。两种构建方式见 [OPUS 说明](docs/OPUS.md)和[归属与许可](android/app/src/main/assets/OPUS-NOTICES.txt)。
- **标准翻译** 由 [Google Translate](https://cloud.google.com/translate) 通过 [ML Kit](https://developers.google.com/ml-kit/language/translation) 提供。60 个语言选项对应 59 个代码，英语内置，简繁中文共用模型，输出可能为简体。非英语组合经英语中转，可能出现语义偏差。[翻译免责声明](https://cloud.google.com/translate/attribution#disclaimer)
- **固定短句** 提供 69 个语言选项，每个 12 句。额外 9 种为高棉语、老挝语、缅甸语、尼泊尔语、僧伽罗语、蒙古语、乌兹别克语、哈萨克语和塞尔维亚语，仅供当面出示。选择对应目的地时可以直接查阅。短句经过 AI 交叉复核，尚未由各语种母语者验收。地区推荐基于 [Unicode CLDR 48](https://github.com/unicode-org/cldr-json/tree/48.0.0)，见[许可](shared/UNICODE-LICENSE.txt)。
- 核对原文，尤其留意金额、时间、否定和预订。安卓和访客页会提示部分未能对应的时间与编号，可能误报或漏报。应用不会自动替你改写意图。听写和翻译均可能出错，务必在确认前核对。

## 连接与隐私

原文最多 600 个 UTF-8 字节，译文最多 1,800 字节。先传原文，后补译文。「已送达」只表示对端收到原文。翻译失败保留原文。内存中显示最近 150 条消息。应用没有聊天记录数据库，本机保存语言、语音设置和离线包偏好。对方截屏、系统任务预览、输入法和扫码工具仍可能接触内容。协议尚未经过独立安全审计，请用非敏感内容测试。

扫码后按双向翻译能力选出一台手机。中英 OPUS 优先，同等能力由出码方负责。两台均有能力时单条失败可回退。双方各有一个语言包无法拼成一套。两边都缺包时只传原文。与 0.2.0 混用时让 0.2.0 出码、新版扫码，仅支持旧版能力。

安卓联网权限用于准备模型，第三方 SDK 可能发送统计和诊断数据，详见 [ML Kit 数据说明](https://developers.google.com/ml-kit/android-data-disclosure)。网页由 GitHub Pages 静态托管，请求网页会带来访问记录。网页按需从相同站点获取公开的听写模型。聊天内容不交给翻译服务器。

如果连接失败，请靠近并保持亮屏，允许「附近设备」，Android 8–11 也可能需要定位权限和系统定位开关。无法广播时交换角色。下载模型失败时检查存储和下载服务可达性。掉线后重新出码。反馈问题时请附机型、系统、扫码角色、屏幕提示和耗时，避免提供聊天内容、设备地址和邀请截图。

## 运行源码

- Android 主体用 Java 编写。使用 JDK 17、SDK 36 和 [Gradle Wrapper](android)。在 android 目录运行 `./gradlew :app:assembleDebug :app:testDebugUnitTest`，Windows 使用 `gradlew.bat`。中文路径下遇到测试进程找不到类时加 `-PntBuildDir=C:\NearTalkBuild\test`。调试包的模型目录独立。语音完整版按[构建说明](docs/VOICE.md#构建)准备两组权重。
- 访客网页在 [web](web) 内。生产使用 HTTPS。JDK 17 与 Node 24 可运行 `node checks/guest.mjs`。用 `python checks/phrases.py` 核对短句表，更新网页数据时加 `--write`。
- iOS 提供 [SwiftUI 和 Core Bluetooth 源码](ios/NearTalk)。在有 Xcode 与 CocoaPods 的 Mac 上执行 `cd ios && pod install --repo-update`，打开生成的工作区并设置签名团队和 Bundle ID。Java/Swift 协议已互测，完整 iOS 应用仍待 Xcode 和真机验证。此次只发布安卓安装包。

## English quick start

Install the [Voice APK](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.2/NearTalk-0.4.2-Voice.apk) on one or both Android phones. The language button at the top opens language and speech settings. For a Chinese–English test, wait for the built-in models to finish preparing.

- **One phone** — Select both languages. Hold your language key to speak, release to review and tap **Translate**. For typed text, choose the target language.
- **Two phones** — Choose **Show code** on one phone and **Scan code** on the other. Speak or type, then send. Tap the languages in the chat header to check which device translates.
- **Invite a guest** — Scan with the other phone’s camera, open in an Android browser with Web Bluetooth, select a language and tap **Connect by Bluetooth**. For optional speech input, tap **Tap to speak** beside an empty field. Approve the 34 MB download, tap again, allow the microphone and speak. Stop recording and check the draft before sending.
