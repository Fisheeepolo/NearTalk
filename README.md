# NearTalk · 面对面语音互译

一部安卓手机就能让两个人轮流说话。两人各用一部手机时，另一人可以通过浏览器扫码加入，也可以使用 NearTalk。**双方说话，各自确认，屏幕直接显示文字。** 只需一台安卓手机准备双方的翻译包。双方各自在自己的设备上听写。聊天使用低功耗蓝牙，无需账号、热点或聊天服务器。

**[下载 Android 0.4.1](https://fisheeepolo.github.io/NearTalk/#download)**　·　[发布页与校验文件](https://github.com/Fisheeepolo/NearTalk/releases/tag/v0.4.1)　·　[语音输入](docs/VOICE.md)　·　[验证记录](docs/TESTS.md)　·　[通信协议](PROTOCOL.md)

<p>
  <img src="docs/guest-041.png" alt="网页访客点按说话" width="30%">
  <img src="docs/voice-review-041.png" alt="同机互译可修改和确认听写结果" width="30%">
  <img src="docs/voice-chat-041.png" alt="双机聊天显示原文与译文" width="30%">
</p>

只装一份 App 的用户可直接看[免安装加入步骤](#只有一台手机装了-neartalk)。

## 两台安卓手机怎么装

两台手机扫**同一个下载码**，或点 [语音完整版 · 406.7 MB](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.1/NearTalk-0.4.1-Voice.apk)。支持 Android 8.0 及以上。安装之后，另留至少 550 MiB 空闲空间用于解包和校验。建议从下载开始预留 1.5 GB 以上。下载需要网络，完整包的简体中文 ⇄ 英语听写、翻译可以从首次启动就断网使用。

<a href="https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.1/NearTalk-0.4.1-Voice.apk"><img src="docs/download-0.4.1.png" width="245" alt="扫码直接下载 NearTalk 0.4.1 语音完整版，两台安卓通用"></a>

1. 打开「语言与离线包」。一台选简体中文，另一台选 English。只测中英可点「保存语言，暂不下载」。等 OPUS-MT 和「语音输入」下的语音包都已就绪。升级会保留之前手动停用的设置，可在原处启用。
2. **先试一台。** 首页进「同机互译」，左右选好语言。首次按住时允许麦克风，然后重新按住自己的语言键说话。每次最多 15 秒，向上滑动取消。松开后可修改，点「确认翻译」。试着说“我想去地铁站”，再换另一边说 “Where can I buy a train ticket?”
3. **再试两台。** 保持蓝牙开启，关闭 Wi-Fi 和移动数据。一台点「出示连接码」，另一台在 NearTalk 内点「扫一扫」。允许附近设备和扫码相机权限，90 秒内完成。保持两端前台。在聊天页按住「按住说话」，松开核对并点「确认发送」。收到消息后直接查看原文和译文。
4. 两个界面的顶部都有「语音」，可切换普通话和粤语、管理离线听写包。0.4.1 已移除播放功能，原来的自动播放设置不再生效。
5. 测试中日、中韩等组合，在同一台手机的「语言与离线包」准备好需要的标准翻译包，再断网重连。离线语音包支持普通话、粤语、英语、日语和韩语。其他语种能否听写取决于本机系统离线识别能力。

本版传送确认后的文字和按需补发的译文，不传原声，不提供实时通话或语音条。有关离线识别、设备限制和构建方法，见[语音使用说明](docs/VOICE.md)。

### 只让一台手机负责翻译

两台都安装语音完整版，在其中一台的「语言与离线包」中点中英 OPUS-MT → 停用。保留语音包。未启用 OPUS 的手机若已下载标准中文包仍可作为备用节点。要验证只有一个节点，可使用本来就没有标准中文包的英语手机。交换出码角色，两轮都应由启用 OPUS 的手机翻译。接收方负责翻译时，发送方只显示自己的原文和送达状态。

[普通版 · 84.9 MB](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.1/NearTalk-0.4.1.apk) 适合需要节省下载量或已有本地模型的手机。它支持系统离线听写，可在应用内单独下载约 242 MB 的语音包与约 226 MB 的中英 OPUS 模型。两种 APK 使用相同应用 ID 和签名，可直接升级 0.3.0 或 0.4.0。安装普通版会保留之前已解包的模型。

## 只有一台手机装了 NearTalk

- **同机互译**　首页进入后，选择左右两门语言。轮流按住自己的语言按钮说话，也可以打字后点对应方向。自由输入需要相应离线包，离开页面会清空对话。聊天期间无需网络、相机或蓝牙。
- **旅行短句**　同机互译里点「旅行短句」，或打开[访客首页](https://fisheeepolo.github.io/NearTalk/)。用两个选择器切换出示语言，点句子放大。安卓还可旋转译文给对面的人看。短句不会发送，也不会自动改写聊天内容。
- **出示下载码**　选择「邀请访客」→「出示下载码」，让对方用相机或扫码工具打开安装页。可反复分享，下载需要网络。
- **免安装网页聊天**　在 App 里选「邀请访客」→「免安装网页聊天」。访客用相机扫码，选惯用语言，点「蓝牙连接」并选择附近的手机。建议用支持网页蓝牙的安卓 Chrome 或 Samsung Internet。扫码工具内的浏览器如不能连接，请改用外部浏览器，详见[扫码说明与兼容性](docs/GUEST-COMPATIBILITY.md)。
- **网页语音输入**　连上后，在空输入框上方点「点按说话」。首次确认下载约 34 MB 的语音包，就绪后再点一次并允许麦克风。说完点「结束录音」，修改或确认文字后点发送箭头。最长 15 秒。可以随时改打字，无需下载语音包。打开网页及首次获取资源需要网络，准备好后可断网保持当前页面聊天。只有确认的文字进入蓝牙消息，翻译在出码手机完成。

请区分下载码与临时邀请。**临时邀请含会话密钥，仅向眼前的对方展示**。别把它发到社交平台、搜索框或在线解码网站。直接访问公开首页不会自动进入某个人的聊天。

## 离线翻译范围

- **OPUS-MT** 使用 Helsinki-NLP 的简体中文 ⇄ 英语模型，手机端每步保留最多 4 个候选。完整版内置模型，普通版可以在设置中自行下载。可停用、删除或恢复。两种构建方式见 [OPUS 说明](docs/OPUS.md)和[归属与许可](android/app/src/main/assets/OPUS-NOTICES.txt)。
- **标准翻译** 由 [Google Translate](https://cloud.google.com/translate) 通过 [ML Kit](https://developers.google.com/ml-kit/language/translation) 提供。60 个语言选项对应 59 个代码，英语内置，简繁中文共用模型，输出可能为简体。非英语组合经英语中转，可能出现语义偏差。[翻译免责声明](https://cloud.google.com/translate/attribution#disclaimer)
- **固定短句** 提供 69 个语言选项，每个 12 句。额外 9 种为高棉语、老挝语、缅甸语、尼泊尔语、僧伽罗语、蒙古语、乌兹别克语、哈萨克语和塞尔维亚语，仅供当面出示。选择对应目的地时可以直接查阅。短句经过 AI 交叉复核，尚未由各语种母语者验收。地区推荐基于 [Unicode CLDR 48](https://github.com/unicode-org/cldr-json/tree/48.0.0)，见[许可](shared/UNICODE-LICENSE.txt)。
- 核对原文，尤其留意金额、时间、否定和预订。安卓和访客页会提示部分未能对应的时间与编号，可能误报或漏报。应用不会自动替你改写意图。听写和翻译均可能出错，务必在确认前核对。

## 连接与隐私

原文最多 600 个 UTF-8 字节，译文最多 1,800 字节。先传原文，后补译文。「已送达」只表示对端收到原文。翻译失败保留原文。内存中显示最近 150 条消息。应用没有聊天记录数据库，本机保存语言、语音设置和离线包偏好。对方截屏、系统任务预览、输入法和扫码工具仍可能接触内容。协议尚未经过独立安全审计，请用非敏感内容测试。

扫码后按双向翻译能力选出一台手机。中英 OPUS 优先，同等能力由出码方负责。两台均有能力时单条失败可回退。双方各有一个语言包无法拼成一套。两边都缺包时只传原文。与 0.2.0 混用时让 0.2.0 出码、新版扫码，仅支持旧版能力。

安卓联网权限用于准备模型，第三方 SDK 可能发送统计和诊断数据，详见 [ML Kit 数据说明](https://developers.google.com/ml-kit/android-data-disclosure)。网页由 GitHub Pages 静态托管，请求网页会带来访问记录。网页按需从相同站点获取公开的听写模型。聊天内容不交给翻译服务器。

如果连接失败，请靠近并保持亮屏，允许「附近设备」，Android 8–11 也可能需要定位权限和系统定位开关。无法广播时交换角色。下载模型失败时检查存储和下载服务可达性。掉线后重新出码。反馈问题时请附机型、系统、扫码角色、错误标识和耗时，避免提供聊天内容、设备地址和邀请截图。

## 运行源码

- Android 主体用 Java 编写。使用 JDK 17、SDK 36 和 [Gradle Wrapper](android)。在 android 目录运行 `./gradlew :app:assembleDebug :app:testDebugUnitTest`，Windows 使用 `gradlew.bat`。中文路径下遇到测试进程找不到类时加 `-PntBuildDir=C:\NearTalkBuild\test`。调试包的模型目录独立。语音完整版按[构建说明](docs/VOICE.md#构建)准备两组权重。
- 访客网页在 [web](web) 内。生产使用 HTTPS。JDK 17 与 Node 24 可运行 `node checks/guest.mjs`。用 `python checks/phrases.py` 核对短句表，更新网页数据时加 `--write`。
- iOS 提供 [SwiftUI 和 Core Bluetooth 源码](ios/NearTalk)。在有 Xcode 与 CocoaPods 的 Mac 上执行 `cd ios && pod install --repo-update`，打开生成的工作区并设置签名团队和 Bundle ID。Java/Swift 协议已互测，完整 iOS 应用仍待 Xcode 和真机验证。此次只发布安卓安装包。

## English quick start

Install the same [Voice APK](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.1/NearTalk-0.4.1-Voice.apk) on both Android phones. Choose Simplified Chinese on one and English on the other. Wait for OPUS-MT and the speech pack. Try **One phone** first. Hold a language key, allow the mic, then hold again and speak. Release to review or slide up to cancel. Tap **Translate** after checking the text.

For two phones, keep Bluetooth on. Choose **Show my code** on one and **Scan a code** on the other. Hold to speak and review before tapping **Send**. Confirmed text and translations travel over Bluetooth. One device can translate both ways. Both screens show text only.

With one app, choose **Invite guest → Chat in a browser**. Scan with a compatible Android browser, choose the language you will speak and connect over Bluetooth. Tap **Tap to speak** above the empty message field. Approve the optional 34 MB download once, then tap again, allow the microphone, speak and tap **Stop recording**. Check the draft and send it. Audio stays on the device. Keep the page in the foreground.
