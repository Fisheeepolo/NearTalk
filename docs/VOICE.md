# NearTalk 0.4.0 · 安卓语音输入和朗读

[下载语音完整版](https://github.com/Fisheeepolo/NearTalk/releases/download/v0.4.0/NearTalk-0.4.0-Voice.apk) · [两台手机上手](../README.md) · [验证记录](TESTS.md)

## 先分清三种能力

| 功能 | 由谁处理 | 需要准备什么 |
| --- | --- | --- |
| 把话变成文字 | 按住说话的手机 | 五语离线语音包，或 Android 12 及以上设备提供的相应系统离线识别 |
| 翻译文字 | 同机模式用本机。双机模式选一台备齐双方语言包的手机 | OPUS-MT 覆盖简体中文与英语，其他语言组合准备标准翻译包 |
| 把译文读出来 | 播放声音的手机 | 本机系统朗读引擎和相应语言的已安装离线声音 |

两个人共用一部手机，只需要在这部手机上准备资源。两部手机各自讲话时，即使一部承担全部翻译，另一部也要能把自己听到的话转为文字。网页访客可以打字。安卓出码方可以正常使用语音输入。

## 在手机上操作

在「语言与离线包」或对话页顶部的「语音」中打开「语音与朗读」。确认语音包已就绪。先用「试听」检查这部手机能否朗读相应语言。默认由用户手动点播。

- **同机互译**　选择两门语言，按住下面对应的语言按钮说话，松开并点「确认翻译」。直接打字时，麦克风键会变为文字的翻译方向键。清空输入框后恢复麦克风键。
- **双机聊天**　一台出示连接码，另一台在应用内扫码。等显示「已连接」，按住「按住说话」说自己的惯用语言。松开后核对草稿，可直接修改。点「确认发送」才发给对方。蓝牙里传的是确认后的文字和按需补发的译文，沿用[文字协议](../PROTOCOL.md)。例如对方本机承担翻译时，自己发出的气泡可能只有原文和送达回执。
- **权限和取消**　首次用语音时才申请麦克风权限。授权后需重新按住说话。每次最长 15 秒。上滑取消，或在校对框选择取消。听写期间也可点提示条取消。离开应用或失去窗口焦点会终止未完成的录音。无障碍点击及键盘可点一次开始、再点一次结束。
- **朗读**　点击气泡中的「朗读译文」。同语种直聊也能点「朗读原文」。打开自动朗读后，同机可自动读两边的译文，双机只自动读收到的译文。应用在后台、用户正录音、校对框打开或有核对提醒时，不会自动读出新译文。开始说话会停止当前朗读。
- **经验**　每次说清楚一件事。核对人名、地名、数字、时间、金额、否定词和语气。要请对方重复，直接说 “Could you say that again?” 比 “Excuse me?” 更明确。校对的是听写内容，后续翻译仍有可能出错。

## 安装包和空间

语音完整版含中英 OPUS-MT 和五语 SenseVoiceSmall 模型，首次运行需从 APK 解包。建议下载前留 1.5 GB，安装后至少再留 550 MiB 可用空间。两组模型共约 449 MiB。系统安装器和其他语言包还会占用额外空间。

普通版可单独下载语音包和 OPUS-MT。请在网络可访问模型来源时提前准备。点击麦克风不触发联网下载。移除语音文件不会删除翻译模型或系统声音。完整版可从 APK 离线恢复，普通版需要重新下载。升级保留语言、模型文件和停用选择。

## 识别与播放边界

- 默认优先使用已就绪的语音包。简体中文或繁体中文可切换普通话与粤语，另外支持英语、日语和韩语。粤语是本机语音偏好，协议仍使用选定的中文标签。不会自动判断说话人，也不保证粤语口语和繁简字形在后续机器翻译中保持一致。
- 其他语种或未安装语音包时，按设备情况使用 Android 的[专用离线识别器](https://developer.android.com/reference/android/speech/SpeechRecognizer#createOnDeviceSpeechRecognizer(android.content.Context))。Android 13 起可查询已装语言，如果服务不能列举语言，只尝试专用离线识别器。系统没有相应能力时请继续打字。语音模型并不覆盖全部 60 个翻译选项。
- 系统朗读只选引擎报告已安装、[不要求网络](https://developer.android.com/reference/android/speech/tts/Voice#isNetworkConnectionRequired())、与目标语言兼容的声音。语音完整版不附带朗读引擎。若无声，先检查媒体音量，再从「语音与朗读」进入系统朗读设置，安装相应离线声音并试听。引擎、可用语种、音质和系统设置入口因厂商而异。
- 录音失败时，检查应用麦克风权限、系统麦克风开关和其他正在用麦克风的应用。等按键提示开始后再讲话。环境太嘈杂或声音太短可能被当作无语音。设备内存不足时关闭其他应用，或改用系统离线听写、打字。当前版本面向前台短句，不提供语音留言、原声传输或实时通话。

## Java 实现

1. [VoicePanel](../android/app/src/main/java/app/neartalk/VoicePanel.java) 管理两种界面的按键、前台状态、权限、校对与确认。单次操作绑定页面、语言和录音请求，取消后丢弃迟到的结果。确认时检查 600 字节 UTF-8 上限。
2. [VoiceCapture](../android/app/src/main/java/app/neartalk/VoiceCapture.java) 选择引擎。系统识别提前返回时，等待松手或时限后才展示草稿。开始听写后出现故障不会私自重新录音。
3. 本地路径使用 AudioRecord 获取 16 kHz、16 位单声道 PCM。Silero VAD 帮助过滤静音，语音特征提取、归一化和 CTC 解码用 Java 编写。SenseVoiceSmall INT8 与 OPUS 复用 ONNX Runtime Android。短音频在内存中处理，不写录音文件。工作线程串行使用语音模型，低内存设备尽早释放空闲模型。在 Android 8.1 及以上，模型输出优先使用仅在本进程中映射的 [SharedMemory](https://developer.android.com/reference/android/os/SharedMemory)。推理结束后可复用，释放或扩容前解除旧映射。较早系统使用直接缓冲区。
4. [VoiceReader](../android/app/src/main/java/app/neartalk/VoiceReader.java) 使用系统 TextToSpeech。主动点播优先于旧队列。离开会话清空播放队列。应用不将原声存档或上传，使用系统听写或朗读时由设备上的相应服务处理声音或文本。请在可控环境测试，避免使用敏感内容。

## 构建

从仓库根目录运行，准备 Python 3.10+、JDK 17 和 Android SDK 36。用两个**不同的仓库外专用目录**准备可选资源。构建属性指向包含 `voice` 或 `opus` 的父目录。脚本核对内置清单的来源、名称、大小和 SHA-256。首次准备需要访问 Hugging Face 和 GitHub。

Windows PowerShell

```powershell
$voice = Join-Path $env:LOCALAPPDATA 'NearTalkBuild\voice-assets-0.4.0'
$opus = Join-Path $env:LOCALAPPDATA 'NearTalkBuild\opus-assets-0.4.0'
python checks/prepare_voice.py --out "$voice"
if ($LASTEXITCODE -ne 0) { throw '语音资源准备失败' }
python checks/prepare_opus.py --out "$opus"
if ($LASTEXITCODE -ne 0) { throw '翻译资源准备失败' }
.\android\gradlew.bat -p android "-PntVoiceAssets=$voice" "-PntOpusAssets=$opus" :app:assembleDebug :app:testDebugUnitTest
```

macOS 或 Linux

```sh
voice="$HOME/NearTalkBuild/voice-assets-0.4.0"
opus="$HOME/NearTalkBuild/opus-assets-0.4.0"
python3 checks/prepare_voice.py --out "$voice" &&
  python3 checks/prepare_opus.py --out "$opus" &&
  ./android/gradlew -p android "-PntVoiceAssets=$voice" "-PntOpusAssets=$opus" :app:assembleDebug :app:testDebugUnitTest
```

省略两项属性可构建普通版。保留任意一项可只打包其中一组资源。在已有输出上给准备脚本加 `--verify-only` 可离线复核。语音脚本接受 `--cache`，缓存根目录需有 `sense/model.int8.onnx`、`sense/tokens.txt` 和 `silero_vad.onnx`。运行 `python checks/test_prepare_voice.py` 测试准备流程。打包后的语音资源位于 `assets/voice/`，三个文件共 241,753,838 字节。翻译模型见 [OPUS 构建说明](OPUS.md)。

## 资源和许可

- [SenseVoiceSmall](https://huggingface.co/FunAudioLLM/SenseVoiceSmall) 由阿里巴巴 FunAudioLLM / FunASR 团队提供。使用 [csukuangfj 发布的 ONNX INT8 模型与词表](https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/tree/2365baeacb507f821a0c8120fcee3d484dba7a07)，随包附 [FunASR 模型许可和说明](../android/app/src/main/assets/voice-licenses/SenseVoiceSmall-MODEL_LICENSE.md)。
- [Silero VAD 6.3](https://github.com/snakers4/silero-vad/tree/v6.3) 用于检测语音活动。相关[署名、来源及许可](../android/app/src/main/assets/voice-licenses/)同时提供在「语音与朗读」中。此次使用预训练模型，未重新训练翻译或语音模型。
