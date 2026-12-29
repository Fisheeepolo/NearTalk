# NearTalk 0.4.2 · 安卓与网页语音输入

[下载语音完整版](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.2/NearTalk-0.4.2-Voice.apk) · [两台手机上手](../README.md) · [验证记录](TESTS.md)

## 谁负责听写和翻译

| 功能 | 由谁处理 | 需要准备什么 |
| --- | --- | --- |
| 安卓听写 | 按住说话的手机 | 五语离线语音包，或 Android 12 及以上的系统离线识别 |
| 网页听写 | 访客的手机 | 可选约 34 MB 多语识别包和兼容浏览器 |
| 翻译文字 | 同机模式用本机。双机模式选一台备齐双方语言包的手机 | OPUS-MT 覆盖简体中文与英语，其他语言组合准备标准翻译包 |

同机互译只需要一部手机有资源。两人各用一部手机时，能打字就可以聊天。要说话的手机自行完成语音识别，出码的安卓手机可以承担双方的翻译。两端都只显示文字。

## 在手机上操作

点安卓首页右上角的语言，再点「语音输入」。对话中可点顶部的波形图标打开「语音设置」，查看语音包是否就绪。网页在连接后操作。

- **同机互译**　选择两门语言，按住下面对应的语言按钮说话，松开并点「确认翻译」。直接打字时，麦克风键会变为文字的翻译方向键。清空输入框后恢复麦克风键。
- **双机聊天**　一台出示连接码，另一台在应用内扫码。等显示「已连接」，按住「按住说话」说自己的惯用语言。松开后核对草稿，可直接修改。点「确认发送」才发给对方。蓝牙里传的是确认后的文字和按需补发的译文，沿用[文字协议](../PROTOCOL.md)。例如对方本机承担翻译时，自己发出的气泡可能只有原文和送达回执。
- **权限和取消**　首次用语音时才申请麦克风权限。授权后需重新按住说话。每次最长 15 秒。上滑取消，或在校对框选择取消。听写期间也可点提示条取消。离开应用或失去窗口焦点会终止未完成的录音。无障碍点击及键盘可点一次开始、再点一次结束。
- **网页访客**　选定说话的语言，连上蓝牙后在空输入框右侧点「点按说话」。首次确认下载后再次点按，授予麦克风权限，看到倒计时再说。点「结束录音」后核对草稿，确认后发送。最长 15 秒。可以取消或丢弃草稿。详见[访客说明](GUEST-COMPATIBILITY.md)。
- **经验**　每次说清楚一件事。核对人名、地名、数字、时间、金额、否定词和语气。要请对方重复，直接说 “Could you say that again?” 比 “Excuse me?” 更明确。校对的是听写内容，后续翻译仍有可能出错。

## 安装包和空间

语音完整版含中英 OPUS-MT 和五语 SenseVoiceSmall 模型，首次运行需从 APK 解包。建议下载前留 1.5 GB，安装后至少再留 550 MiB 可用空间。两组模型共约 449 MiB。系统安装器和其他语言包还会占用额外空间。

普通版可单独下载语音包和 OPUS-MT。请在网络可访问模型来源时提前准备。点击麦克风不触发联网下载。移除语音文件不会删除翻译模型。完整版可从 APK 离线恢复，普通版需要重新下载。升级保留语言、模型文件和停用选择。

## 识别边界

- 默认优先使用已就绪的语音包。简体中文或繁体中文可切换普通话与粤语，另外支持英语、日语和韩语。粤语是本机语音偏好，协议仍使用选定的中文标签。不会自动判断说话人，也不保证粤语口语和繁简字形在后续机器翻译中保持一致。
- 其他语种或未安装语音包时，按设备情况使用 Android 的[专用离线识别器](https://developer.android.com/reference/android/speech/SpeechRecognizer#createOnDeviceSpeechRecognizer(android.content.Context))。Android 13 起可查询已装语言，如果服务不能列举语言，只尝试专用离线识别器。系统没有相应能力时请继续打字。语音模型并不覆盖全部 60 个翻译选项。
- 网页端识别模型较小，长句、噪声、口音、专有名词和数字可能显著影响结果。简体和繁体中文都使用普通话识别，仅通过固定提示引导字形。世界语、爱尔兰语请打字。没有测试所有语种的准确率。不要根据能选语言推断识别质量。
- 录音失败时，检查应用麦克风权限、系统麦克风开关和其他正在用麦克风的应用。等按键提示开始后再讲话。环境太嘈杂或声音太短可能被当作无语音。设备内存不足时关闭其他应用，或改用系统离线听写、打字。当前版本面向前台短句，不提供语音留言、原声传输或实时通话。

## Java 实现

1. [VoicePanel](../android/app/src/main/java/app/neartalk/VoicePanel.java) 管理两种界面的按键、前台状态、权限、校对与确认。单次操作绑定页面、语言和录音请求，取消后丢弃迟到的结果。确认时检查 600 字节 UTF-8 上限。
2. [VoiceCapture](../android/app/src/main/java/app/neartalk/VoiceCapture.java) 选择引擎。系统识别提前返回时，等待松手或时限后才展示草稿。开始听写后出现故障不会私自重新录音。
3. 本地路径使用 AudioRecord 获取 16 kHz、16 位单声道 PCM。Silero VAD 帮助过滤静音，语音特征提取、归一化和 CTC 解码用 Java 编写。SenseVoiceSmall INT8 与 OPUS 复用 ONNX Runtime Android。短音频在内存中处理，不写录音文件。工作线程串行使用语音模型，低内存设备尽早释放空闲模型。在 Android 8.1 及以上，模型输出优先使用仅在本进程中映射的 [SharedMemory](https://developer.android.com/reference/android/os/SharedMemory)。推理结束后可复用，释放或扩容前解除旧映射。较早系统使用直接缓冲区。

## 浏览器如何听写

[网页录音控制器](../web/dictation.js)只把识别结果填入可编辑的输入框。访客主动授权后，浏览器用 MediaRecorder 录制短句，转成 16 kHz 单声道样本，交给[独立线程](../web/voice/worker.js)在本地识别。应用不保存录音，不调用在线语音服务，也不会在识别完成时自动提交。页面切到后台会中断录音。识别包下载完成后需要再次点按才开始录音。

网页首次加载和首次获取模型需要网络。两份大文件只在访客确认后从网页同一站点获取。若浏览器允许使用 [Cache Storage](https://developer.mozilla.org/en-US/docs/Web/API/Cache)，可跨会话复用。每次读取都会复核文件大小和 SHA-256。隐私模式、空间不足或清理网站数据可能导致下次再下载。请勿把“模型已缓存”理解成关网后一定能首次打开邀请链接。

网页使用多语 Whisper Tiny Q5_1，按访客选择的语言听写。中文使用普通话，简繁选择通过固定提示引导，不能保证每个字都符合预期。模型、编译步骤和许可见[浏览器构建说明](../checks/guest/wasm/README.md)。长句和噪声下的[实测误差](TESTS-0.4.1.md)较大，确认草稿时请检查关键信息。

## 构建

从仓库根目录运行，准备 Python 3.10+、JDK 17 和 Android SDK 36。用两个**不同的仓库外专用目录**准备可选资源。构建属性指向包含 `voice` 或 `opus` 的父目录。脚本核对内置清单的来源、名称、大小和 SHA-256。首次准备需要访问 Hugging Face 和 GitHub。

Windows PowerShell

```powershell
$voice = Join-Path $env:LOCALAPPDATA 'NearTalkBuild\voice-assets-0.4.2'
$opus = Join-Path $env:LOCALAPPDATA 'NearTalkBuild\opus-assets-0.4.2'
python checks/prepare_voice.py --out "$voice"
if ($LASTEXITCODE -ne 0) { throw '语音资源准备失败' }
python checks/prepare_opus.py --out "$opus"
if ($LASTEXITCODE -ne 0) { throw '翻译资源准备失败' }
.\android\gradlew.bat -p android "-PntVoiceAssets=$voice" "-PntOpusAssets=$opus" :app:assembleDebug :app:testDebugUnitTest
```

macOS 或 Linux

```sh
voice="$HOME/NearTalkBuild/voice-assets-0.4.2"
opus="$HOME/NearTalkBuild/opus-assets-0.4.2"
python3 checks/prepare_voice.py --out "$voice" &&
  python3 checks/prepare_opus.py --out "$opus" &&
  ./android/gradlew -p android "-PntVoiceAssets=$voice" "-PntOpusAssets=$opus" :app:assembleDebug :app:testDebugUnitTest
```

省略两项属性可构建普通版。保留任意一项可只打包其中一组资源。在已有输出上给准备脚本加 `--verify-only` 可离线复核。语音脚本接受 `--cache`，缓存根目录需有 `sense/model.int8.onnx`、`sense/tokens.txt` 和 `silero_vad.onnx`。运行 `python checks/test_prepare_voice.py` 测试准备流程。打包后的语音资源位于 `assets/voice/`，三个文件共 241,753,838 字节。翻译模型见 [OPUS 构建说明](OPUS.md)。

## 资源和许可

- [SenseVoiceSmall](https://huggingface.co/FunAudioLLM/SenseVoiceSmall) 由阿里巴巴 FunAudioLLM / FunASR 团队提供。使用 [csukuangfj 发布的 ONNX INT8 模型与词表](https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/tree/2365baeacb507f821a0c8120fcee3d484dba7a07)，随包附 [FunASR 模型许可和说明](../android/app/src/main/assets/voice-licenses/SenseVoiceSmall-MODEL_LICENSE.md)。
- [Silero VAD 6.3](https://github.com/snakers4/silero-vad/tree/v6.3) 用于检测语音活动。相关[署名、来源及许可](../android/app/src/main/assets/voice-licenses/)同时提供在「语音设置」中。此次使用预训练模型，未重新训练翻译或语音模型。
