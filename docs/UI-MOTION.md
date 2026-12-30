# NearTalk 0.4.2 前端动效验收

本轮沿用已确认的交互原型。接手基线为 `8e6f83e`，集成分支为 `Fingxing2025/monkfish`。Web 访客页已发布。Android 完整离线调试包 `755f3ac` 已覆盖安装到一台华为 ALP-AL00。双向聊天通过。**真机卡顿仍超出目标，性能验收未通过。** 后续小屏修正、模拟器兼容和窗口调整只装在 Android 15 模拟器，未再操作手机。

## 版本与交付

| 部分 | 版本 | 核验 |
| --- | --- | --- |
| Web 访客端 | `7db1f53`、`be84f2d` | 发布后通过 HTTPS 取回入口、脚本和样式，与本地构建逐一校验一致 |
| Android 华为实测 | `9e2fa86`、`755f3ac` | API 29，1440×2560，640 dpi。手机保留 `755f3ac` |
| Android 模拟器 | `058562d`、`313a034`、`5af8d40`、`22db326`、`8a01b1c` | API 35，320×568 dp，字号 1.3 倍。最后安装 `8a01b1c` |
| 验收脚本 | `checks/motion_android.py`、`checks/phone_e2e_join.mjs`、`checks/relay_e2e.mjs` | 检查控件、转场、窗口常亮、完整二维码、输入框、回执及断线 |

两个包均为包含 OPUS-MT 和 SenseVoice 的 debug 包，已分别核对设备 base.apk 与本地 APK 的 SHA-256。没有替换公开下载包，未改后端、模型权重、Nginx 或旧版静态访客页。

| 文件 | 字节数 | SHA-256 |
| --- | ---: | --- |
| `NearTalk-755f3ac.apk` | 429,773,186 | `be7bacc81b7176779ba97556012eabaf4a88439b5fbc8a1df37224d18274651e` |
| `NearTalk-8a01b1c.apk` | 430,063,555 | `327c2ff50b5800a01ebde3df8da2c2400ebf0f4527c466c050b26c366c2e6104` |

网页只更新了 `index.html`、`assets/index-C8oOYzFb.js` 和 `assets/index-CikGCQx-.css`。入口采用同目录原子替换。当前入口 SHA-256 为 `3bb1e868166542d5315942070d5167e1092477f186c628ad2ac7e336cbebd668`。旧版 JS 和 CSS 仍可访问。回滚前先确认入口仍是本版，再校验部署账户私有目录 `~/.neartalk-rollback/ui-20261230-220102/index.html` 的 SHA-256 与旧入口 `bc5392ec69d7396707d0e4e186e49444cec32dc8df70d891d0b5f6cf63b961db` 一致。核对旧资源后，把旧入口复制到站点目录的临时文件并以 0644 权限原子替换，复查 HTTPS 和跨端收发。未触发回滚。

## 交互与状态

- 两端使用有方向的页面转场、按下缩放和松开回弹、弹层淡入、消息入场与翻转大字。保留系统减少动效路径。
- Android 保留首页的静态布局，离场时屏蔽操作与无障碍焦点。在首页空闲时预先创建、测量一次性空白翻译页，实际进入后才绑定输入和语音按钮。使用过的翻译页不进入缓存。切换页面、语言不匹配或收到内存压力通知时丢弃预备页。
- Android 发送键和语音键共用等宽区域，实际发送键宽 52dp。Web 输入框宽度也在切换前后实测一致。结束弹窗支持取消、Esc、焦点恢复和明确确认。断线保留原文和草稿，未确认消息标记送达未知，停用发送。
- 旧的翻译回调不会继续修改新页面。用户关闭在线翻译时，Web 隐藏在线重试。退出聊天同步关闭大字展示。Android 从 `22db326` 开始按消息跟踪在线请求，关闭在线时用该条原文及语言对尝试本地补译，断线后停止等待动画并关闭重试。
- Android 小屏英文标题、语言切换按钮、聊天双方语言名和输入栏适应大字号。邀请页按可用高度放置二维码，说明可以滚动查看。320×568 dp 的首屏二维码可见区域从 464×238 px 修正为 411×411 px。

## 回归与边界

| 验证 | 结果 |
| --- | --- |
| Android 构建 | OPUS-MT 和 SenseVoice 资源校验、完整 debug APK 构建通过。Debug、Release 各运行同一组 62 个单测，均无失败或跳过。Release lint 为 0 错误，华为版 49 警告，后续版 48 警告 |
| Web 构建 | 类型检查、15 个 Vitest 用例、Vite 生产构建通过。旧访客回归 `checks/guest.mjs` 通过，含模拟 GATT，不能据此认定蓝牙真机已测 |
| 正式网页 + Java 测试主机 | Chromium 和 Mac WebKit 禁用 Web Bluetooth，完成真实 HTTPS/WSS 房间、双向原文、回执与线上 M2M100。浏览器模拟翻译接口 504，仍可发送和取得回执。由测试主机发送预设补译，核对 OPUS 来源标签。再实际关闭测试房间的 WSS，检查断线横幅、草稿和发送禁用 |
| 正式网页 + 华为 `755f3ac` | 手机蓝牙开启，浏览器禁用 Web Bluetooth。Chromium 与 Mac WebKit 各完成一次真实联网邀请、双向原文、双方回执、译文来源、输入框尺寸检查和结束确认。只在内存读取本次测试二维码。手机收到英文问路句和中文译文。手机回复为 ADB 注入的合成英文，手机选定源语言是中文，该方向只验证传输与来源显示，未据此评判翻译质量 |
| 正式网页 + 模拟器 `8a01b1c` | Android 蓝牙和动画关闭，Chromium、Mac WebKit 禁用 Web Bluetooth。两个浏览器均由测试脚本在内存解码首屏完整的 411×411 px 邀请码并加入。沿用华为合成用例，双向原文、双方回执、中文译文、M2M100 来源、编辑框宽度和 52 dp 发送键、结束聊天均通过。未使用实体相机 |
| Web 界面 | 两个浏览器各测试 12 种首页语言、阿拉伯语 RTL、深浅色、短句、旋转、320×568、390×844、1280×780。1.3 倍为页面文字计算字号放大，320×330 模拟键盘可用高度，减少动效使用 Playwright 媒体仿真 |
| Web 帧开销 | 从点击加入开始的 Chromium 正式页样本中，PerformanceObserver 未记录超过 50ms 的主线程长任务。初始加载不在样本内。没有据此推断 WebKit 所有帧耗时 |
| 华为当面翻译 | 输入合成英文，译成中文，打开大字，旋转并转回，确认清空后回首页。临时改用中法离线组合，出现缺包提示及下载确认。弹窗在自动点击取消之前已关闭，无法断言取消或下载结果 |
| Android 15 模拟器小屏 | 英文界面，320×568 dp，1.3 倍字体，关闭系统动画。检查首页、语言交换、弹出软键盘、双方向按钮、翻译、放大、180° 旋转和清空。切至英法离线组合，取消下载仍保留草稿。重新进入当面翻译为空白。提交问路句后立即切换离线，保留原文并显示「车站在哪里？」和 Local · OPUS-MT，无等待残留 |
| Android 15 模拟器离线模型 | 最初 `ModelProbe` 在 ARM64 Ranchu 模拟器触发 SIGILL。定位到 ONNX Runtime 的 RDSVL 指令，`313a034` 起仅在此类模拟器禁用 KleidiAI，物理设备保持默认。修改后实际 OPUS-MT 英译中、中译英均成功，返回 `INSTRUMENTATION_CODE: -1` |

本轮未验证两台鸿蒙 4、iPhone、华为关闭蓝牙、真实麦克风或两台实体手机蓝牙直连。没有对 Android 每个转场逐帧验收。以下结论只覆盖表内设备与场景。

## Android 真机性能

每组从相同滚动位置开始，五次按控件 ID 打开当面翻译，确认编辑框可见后返回。每组先清空该应用的 gfxinfo 统计。测量时未录屏，保留手机原有动画时长倍率 0.5。表中卡顿帧为系统 `Janky frames`，与超过 32ms 的帧数是两个指标。

| 版本 | 首页位置 | 卡顿帧 / 总帧 | 占比 | P95 | P99 |
| --- | --- | --- | --- | --- | --- |
| 9e2fa86 | 顶部 | 44 / 149 | 29.53% | 69ms | 129ms |
| 9e2fa86 | 滚动后 | 25 / 147 | 17.01% | 46ms | 89ms |
| 755f3ac | 顶部首次 | 28 / 131 | 21.37% | 57ms | 97ms |
| 755f3ac | 滚动后 | 46 / 143 | 32.17% | 38ms | 48ms |
| 755f3ac | 顶部复测 | 45 / 144 | 31.25% | 34ms | 38ms |

P95 缩短，卡顿占比波动较大，滚动后的一组变差。三组 `755f3ac` 数据均超过 5% 目标。该机每次只返回末尾 10 行逐帧时间。按 `FrameCompleted - IntendedVsync`，滚动后两条相邻记录约为 40.5 和 39.1 ms，顶部复测为 42.4 和 35.5 ms。每对首条的 Flags 为 1，不能直接折算为系统统计的卡顿帧。未满足无连续超 32 ms 帧的要求。早期固定坐标脚本未逐轮核对页面，排除在比较之外。

## 窗口布局对照

华为顶部复测的 42.4 ms 记录中，`PerformTraversalsStart` 到 `DrawStart` 占 28.9 ms。仅凭这一条无法确定瓶颈。在 Android 15 模拟器另做系统跟踪，发现当面翻译开关屏幕常亮时触发窗口重新布局。版本 `8a01b1c` 将常亮开关放入入场结束回调，取消转场时不执行过期回调，禁用动画时立即执行。模拟器跟踪确认，进出页面的窗口重排都已移到转场末尾。五轮窗口标志检查、快速返回及关闭动画后回首页均通过。

以下均为软件渲染模拟器、0.5 倍动画、滚动至当面翻译按钮附近的五轮结果。两次起始按钮中心纵坐标分别为 483 和 480 px。

| 版本 | 卡顿帧 / 总帧 | 占比 | P95 | P99 |
| --- | --- | --- | --- | --- |
| 22db326 | 38 / 211 | 18.01% | 44ms | 89ms |
| 8a01b1c | 35 / 188 | 18.62% | 38ms | 46ms |
| 8a01b1c 加窗口标志检查 | 39 / 182 | 21.43% | 44ms | 65ms |

慢帧耗时和占比有波动，未证明整体卡顿率下降。以上数据不能推算华为表现。下一步应在目标鸿蒙机上对照 Perfetto 中的窗口重排、主线程布局、RenderThread 和 GPU 合成耗时。

## 可复测入口

在仓库根目录使用 JDK 17、已安装 Android SDK、Node 和项目 Playwright。下面的联网检查会创建临时测试房间，使用合成句子。手机脚本会操作已在前台的测试应用。请避免同时操作测试设备。

```sh
./build-full-apk.sh
./android/gradlew -p android :app:testReleaseUnitTest :app:lintRelease
(cd web-app && npm run typecheck && npm test && npm run build)
node checks/guest.mjs
NODE_USE_SYSTEM_CA=1 NT_MOTION_ONLY=1 node checks/relay_e2e.mjs
# 先设置 ANDROID_SERIAL 指向测试设备，确保当面翻译按钮在首页可见
python3 checks/motion_android.py top
# 在可读取窗口标志的系统另测常亮开关
python3 checks/motion_android.py awake --check-awake
# 手机每次重新打开联网邀请后，各执行一次
node checks/phone_e2e_join.mjs - chromium
node checks/phone_e2e_join.mjs - webkit
```

设置 `NT_WEB_DIST="$PWD/web-app/dist"` 可在发布前加载本地构建，只替换访客页入口和同源打包资源，API 与 WSS 仍走真实服务。省略该变量即测试正式网页。此轮动效测试跳过了重复加入场景。回执未知和禁止自动重发另有组件测试覆盖。

本地证据保存在 `output/playwright/`。正式网页测试见 `production/`，华为见 `final-chromium/`、`final-webkit/` 和 `android-{warm,warm-scrolled,final-top}.txt`。模拟器见 `emu-window-*/`、`emu-opus-latest.txt`、`emu-mode-toggled.png`、`android-emu-*.txt` 和 `emu-nav*.trace`。三份无声 MP4 供检查交互，不能按视频编码帧率判断应用帧率。
