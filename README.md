# NearTalk · 面对面聊天

两台手机当面扫码，通过低功耗蓝牙互发短消息。无需互联网、局域网、热点或账号。

**[下载 Android 试用版 v0.1.0](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.1.0/NearTalk-0.1.0.apk)**　·　[发布说明与校验文件](https://github.com/Fisheeepolo/NearTalk/releases/tag/v0.1.0)　·　[通信协议](PROTOCOL.md)

<p>
  <img alt="选择惯用语言和出码方式" src="docs/home.png" width="30%">
  <img alt="中文界面上的双向测试消息和回执" src="docs/chat-cn.png" width="30%">
  <img alt="英文界面上的双向测试消息和回执" src="docs/chat-en.png" width="30%">
</p>

## 两台 Android 手机怎么试

1. 两台手机安装同一个 APK，打开系统蓝牙，保持 NearTalk 在前台。应用可在断网时运行。
2. 首页分别选择惯用语言，例如一台选简体中文，另一台选 English。语言设置只保存在本机。界面文字跟随系统语言，支持中文和英文。
3. A 点「出示连接码」，B 在 NearTalk 内点「扫一扫」。允许附近设备权限和扫码所需的相机权限。连接码 90 秒有效。
4. 确认两边都显示「已连接」和对方的语言。各点一次「发送测试消息」，确认对方收到原文，发送方看到「已送达」。也可以直接打字。
5. 点击「结束」并确认，换另一台出码再试。扫码端显示从识别二维码到可聊天的耗时，出码端只计订阅后的双向验证。消息旁的往返耗时包含对方回执。

**此版本仅发送原文。** 已支持交换 24 种惯用语言选项，尚未接入自动翻译。单条消息上限为 600 个 UTF-8 字节。会话在内存中保留最近 150 条消息。

| 平台 | 当前状态 |
| --- | --- |
| Android 8.0 及以上 | Java 原生客户端，有已签名的测试 APK。部分手机不支持 BLE 广播。 |
| iPhone，iOS 16 及以上为工程目标 | 提供 SwiftUI、Core Bluetooth 和 Xcode 工程。协议代码已与 Java 双向互测，完整 iOS 应用尚未在 Xcode 编译或上真机。 |

## 连接问题

- **无法广播**　交换角色，让支持 BLE 广播的一台出码。双方都无法广播时无法使用此模式。
- **找不到设备**　两台手机靠近并保持亮屏，重新生成连接码。手机系统相机无法代替应用内扫码。不要重复快速开关扫描，系统可能限流。
- **权限问题**　Android 12 及以上检查「附近设备」。Android 8–11 的蓝牙扫描可能需要定位权限及系统定位开关。应用不会读取 GPS 坐标。
- **连接断开**　退出后旧码无法恢复会话。未确认的消息可能没有送达。请重新出码。
- 反馈时请附机型、系统版本、哪台出码、错误标识和耗时。请勿公开连接码、聊天内容、设备地址等隐私信息。

## 隐私和边界

本次 APK 未声明联网权限。二维码含一次性会话密钥，**仅让眼前的对方扫码，不要截图、转发或直播二维码**。扫码证明持有邀请，不能证明真实身份。此测试协议未经独立安全审计，不应用于敏感对话。聊天内容不会主动写入数据库，但无法控制对方截屏、系统任务缩略图或第三方输入法。

## 从源码运行

- **Android**　用 Android Studio 打开 [android](android)。使用 JDK 17、Android SDK 36 和 Gradle Wrapper。运行 `./gradlew :app:assembleDebug :app:testDebugUnitTest`，Windows 用 `gradlew.bat`。在部分 Windows 非英文路径下，若测试进程找不到类，可指定独立英文路径，例如 `gradlew.bat -PntBuildDir=C:\NearTalkBuild\test :app:testDebugUnitTest`。调试版与发布版签名不同，不能直接覆盖安装。
- **iOS**　用 Mac 上的 Xcode 16 或更新版本打开 [NearTalk.xcodeproj](ios/NearTalk.xcodeproj)，选择自己的签名团队和可用的 Bundle ID，再选择 iPhone 真机运行。项目使用系统框架，无需额外安装第三方库。
- **协议互测**　在安装了 JDK、Swift 和 Python 3 的 Mac 上运行 `python3 checks/interop.py`。脚本通过两个独立进程交叉收发 20 字节分片。详见[验证记录](docs/TESTS.md)。

## English

NearTalk pairs two nearby phones with an in-app QR scan and exchanges short text over Bluetooth LE. No network or account is needed during a chat. Install the same Android APK on both phones. Choose **Show my code** on one phone and **Scan a code** on the other. Keep the invitation private. Tap **Send test message** on both sides and look for **Delivered**. Language preferences are exchanged, and messages are still displayed in the original language. The iOS project is source only.
