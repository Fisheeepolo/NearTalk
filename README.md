# NearTalk · 面对面离线翻译

两台手机在 NearTalk 里扫码，直接用低功耗蓝牙收发文字。**只要其中一台备齐两种语言，就能在两台手机都断网时双向翻译。** 无需账号、路由器、热点或聊天服务器。

**[下载 Android 测试版 v0.2.0](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.2.0/NearTalk-0.2.0.apk)**　·　[发布说明与校验文件](https://github.com/Fisheeepolo/NearTalk/releases/tag/v0.2.0)　·　[验证记录](docs/TESTS.md)　·　[通信协议](PROTOCOL.md)

<p>
  <img alt="A 的中日离线包都已就绪" src="docs/packs.png" width="30%">
  <img alt="A 的聊天页显示本机负责双向翻译" src="docs/chat-cn.png" width="30%">
  <img alt="B 没有语言包，仍能收到日文译文" src="docs/chat-peer.png" width="30%">
</p>

## 只给一台手机下载语言包

两台 Android 8.0 及以上的手机都安装同一个 APK。可以直接升级 v0.1.0，**新旧版本不能混用**。第一次打开时可直接设置，以后可在首页「语言与离线包」修改。界面随系统显示中文或英文，聊天语言由自己选择。

1. **A 联网准备**　惯用语言选「简体中文」，点「按目的地推荐」搜索日本，勾选日语。也可以点「直接选择语言」选日语。点「保存并准备离线包」。回到设置，等中文和日语都显示「离线可用」。
2. **B 不下载**　惯用语言选「日本語」，点「保存语言，暂不下载」。如果这台手机之前下载过包，可在「管理已下载」中查看和删除。请勿为了测试删除需要的语言包。
3. **两台都断网**　关闭 Wi-Fi、热点和移动数据，保留蓝牙。A 点「出示连接码」，B 在应用中点「扫一扫」。允许附近设备权限和扫码所需的相机权限。连接码 90 秒有效。
4. **检查谁负责翻译**　A 应显示「本机负责双向翻译」，B 显示「对方负责双向翻译」。双方各点一次「发送测试消息」，再各自输入一句不同的话。A 应看到中文译文，B 应看到日文译文，都能核对原文。
5. **交换扫码角色**　结束聊天，由 B 出码，A 扫码。A 仍应负责两个方向的翻译。

想更快试用，可把日语换成 English。英语已内置，A 只需下载中文包。更多语言可通过国家或地区推荐，也可直接多选。语言推荐来自 [Unicode CLDR 48](https://github.com/unicode-org/cldr-json/tree/48.0.0)，只作参考，见[数据许可](shared/UNICODE-LICENSE.txt)。

## 消息和翻译

- 先发原文，翻译完成后更新同一条消息。「已送达」确认对端应用收到了原文。退出后消息清空。接收方优先看到译文，下方保留原文。
- 扫码时只交换惯用语言和是否具备该语言组合的双向翻译能力。目的地、语言包清单、账号和安装包均不通过此协议传送。
- 两边都备齐语言时，出码方负责翻译，另一方可以在单条翻译失败时接手。双方都缺包时只传原文。同一种语言直接聊天。语言包需存放在同一台手机上，两个手机各有一半无法合并使用。
- 支持 60 个语言选项，对应 59 个语言代码。简繁中文共用中文模型，输出可能是简体。文字由 [Google Translate](https://cloud.google.com/translate) 通过 [ML Kit 端侧翻译](https://developers.google.com/ml-kit/language/translation) 提供。非英语之间的翻译可能经英语中转，请核对原文。[翻译免责声明](https://cloud.google.com/translate/attribution#disclaimer)
- 原文最多 600 个 UTF-8 字节。单条翻译失败或超出 1800 字节时仍可查看原文。会话在内存中显示最近 150 条消息。

## 下载和连接问题

- **缺少离线包**　确认至少一台手机上同时具备双方所用语言。联网下载时建议保留足够空间，单个语言包约 30 MB。下载完成后重新扫码协商翻译能力。
- **下载失败或一直等待**　确认网络可以访问 ML Kit 模型下载服务。默认使用不计费的 Wi-Fi，可以在保存时允许本次使用流量。失败后回到语言设置，重新点「保存并准备离线包」。缺包不影响蓝牙原文聊天。
- **无法广播**　交换角色，让支持 BLE 广播的一台出码。双方都无法广播时无法使用此模式。
- **找不到设备**　两台手机靠近并保持亮屏，重新生成连接码。手机系统相机无法代替应用内扫码。不要重复快速开关扫描，系统可能限流。
- **权限问题**　Android 12 及以上检查「附近设备」。Android 8–11 的蓝牙扫描可能需要定位权限及系统定位开关。应用不会读取 GPS 坐标。
- **连接断开**　退出后旧码无法恢复会话。未确认的消息可能没有送达。请重新出码。
- 反馈时请附机型、系统版本、哪台出码、错误标识和耗时。请勿公开连接码、聊天内容、设备地址等隐私信息。

## 隐私和边界

配对、收发和翻译不依赖互联网。应用申请联网权限用于下载离线包，第三方 SDK 也可能发送诊断和使用统计。NearTalk 不把消息提交给云端翻译服务，详见 [ML Kit 数据说明](https://developers.google.com/ml-kit/android-data-disclosure)。本机保存语言偏好和下载选择。

二维码含临时会话密钥，**仅让眼前的对方扫码，不要截图、转发或直播二维码**。持有二维码不能证明真实身份。协议尚未经过独立安全审计，请使用非敏感内容测试。应用不会主动把聊天写入数据库，无法控制对方截屏、系统任务缩略图或第三方输入法。

## 从源码运行

- **Android**　用 Android Studio 打开 [android](android)。使用 JDK 17、Android SDK 36 和 Gradle Wrapper。运行 `./gradlew :app:assembleDebug :app:testDebugUnitTest`，Windows 用 `gradlew.bat`。在 Windows 非英文路径下，若测试进程找不到类，可指定独立英文路径，例如 `gradlew.bat -PntBuildDir=C:\NearTalkBuild\test :app:testDebugUnitTest`。调试版使用独立的应用 ID，离线包与测试发布版不共享。
- **iOS 16+**　提供 [SwiftUI 和 Core Bluetooth 源码](ios/NearTalk)。在装有 Xcode 和 CocoaPods 的 Mac 上执行 `cd ios && pod install --repo-update`。打开生成的 `NearTalk.xcworkspace`，设置签名团队和可用的 Bundle ID，使用 iPhone 真机。Java/Swift 通信协议已互测，完整 iOS 应用尚未在 Xcode 编译和真机验证。本次没有可安装的 IPA。
- **协议互测**　在安装了 JDK 17、Swift 和 Python 3 的 Mac 上运行 `python3 checks/interop.py`。通过两个独立进程交叉收发 20 字节分片。见[互测记录](docs/TESTS.md)。

## English

Install the same Android v0.2.0 APK on both phones. Set each preferred language. Only **one phone** needs both language models. Choose **Save & prepare packs** there, then **Continue without downloading** on the other device. Once the packs are ready, disconnect both phones from the internet, leave Bluetooth on, and choose **Show my code** on one phone and **Scan a code** on the other. Each phone can send and receive texts in its own language. Test both directions and switch QR roles. Translations are powered by [Google Translate](https://cloud.google.com/translate) on device. Check the original text for errors. The iOS client is provided as source and awaits Xcode and device testing.
